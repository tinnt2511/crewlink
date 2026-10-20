package vn.crewlink.graph.internal;

import vn.crewlink.graph.GraphUnavailableException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.WorkSiteChanged;
import vn.crewlink.policy.PolicyChanged;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.roster.RosterQuery;

/**
 * Đối soát PostgreSQL → Neo4j: so số node/cạnh rồi áp lại snapshot Postgres (idempotent) và dọn phần dư.
 * <p>
 * Phủ: Skill, Line, ShiftSlot, OrgUnit, WorkSite; cạnh HAS_SKILL, REQUIRES, ROSTERED, WANTS_SWAP (active), PARENT_OF,
 * MANAGES, ASSIGNED_TO, WORKS_AT, REPORTS_TO; và node Employee mồ côi (có trong Neo4j nhưng không còn trong Postgres). Node
 * Employee thiếu trong Neo4j không tính lệch vì node chỉ sinh khi nhân viên xuất hiện trong một quan hệ.
 * Chưa phủ: PayComponent/FormulaVersion, DELEGATES_TO và ON_LEAVE/LeavePeriod (module payroll/workflow chưa có API snapshot công khai).
 * <p>
 * Phần dư chỉ bị xóa khi {@code at} cũ hơn mốc snapshot, nên node/cạnh do event mới hơn tạo ra trong lúc đối soát không bị xóa nhầm.
 */
@Service
class GraphReconciliationService {
	private static final Logger log = LoggerFactory.getLogger(GraphReconciliationService.class);
	/** Khóa định danh node/cạnh trong Neo4j; cùng định dạng với khóa dựng từ snapshot Postgres để so sánh tập (không bù trừ số lượng). */
	private static final String NODE_KEYS = """
			MATCH (n) WHERE (n:Skill OR n:Line OR n:ShiftSlot OR n:OrgUnit OR n:WorkSite OR n:Policy) AND n.tenantId IS NOT NULL AND n.at IS NOT NULL
			RETURN head(labels(n)) + ':' + n.id AS k
			""";
	private static final String EDGE_KEYS = """
			MATCH (a)-[r]->(b) WHERE type(r) IN ['ROSTERED', 'PARENT_OF', 'WORKS_AT', 'REPORTS_TO', 'MANAGES']
			   OR (type(r) = 'WANTS_SWAP' AND r.active = true)
			RETURN type(r) + ':' + a.id + '>' + b.id AS k
			UNION ALL
			MATCH (a)-[r:ASSIGNED_TO]->(b) RETURN 'ASSIGNED_TO:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:HOLDS]->(b) RETURN 'HOLDS:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:APPLIES_TO]->(b) RETURN 'APPLIES_TO:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:HAS_SKILL]->(b) RETURN 'HAS_SKILL:' + a.id + '>' + b.id + '>' + toString(r.level) AS k
			UNION ALL
			MATCH (a)-[r:REQUIRES]->(b) RETURN 'REQUIRES:' + a.id + '>' + b.id + '>' + toString(r.minLevel) AS k
			""";
	private static final String ORPHAN_EMPLOYEES = """
			MATCH (e:Employee) WHERE e.tenantId IS NOT NULL AND NOT e.id IN $ids AND coalesce(e.at, -1) < $snapshotAt
			RETURN count(e) AS c
			""";
	private static final String PRUNE_ORG_NODES = """
			MATCH (n) WHERE (n:OrgUnit OR n:WorkSite) AND n.tenantId IS NOT NULL AND NOT n.id IN $ids AND coalesce(n.at, -1) < $snapshotAt
			DETACH DELETE n
			""";
	private static final String PRUNE_POLICIES = """
			MATCH (p:Policy) WHERE p.tenantId IS NOT NULL AND coalesce(p.at, -1) < $snapshotAt DETACH DELETE p
			""";
	private static final String PRUNE_EMPLOYEES = """
			MATCH (e:Employee) WHERE e.tenantId IS NOT NULL AND NOT e.id IN $ids AND coalesce(e.at, -1) < $snapshotAt
			DETACH DELETE e
			""";
	private static final String PRUNE_ORG_EDGES = """
			MATCH ()-[r]->() WHERE type(r) IN ['PARENT_OF', 'ASSIGNED_TO', 'WORKS_AT', 'REPORTS_TO', 'MANAGES'] AND coalesce(r.at, -1) < $snapshotAt
			DELETE r
			""";
	private final RosterQuery roster;
	private final OrganizationQuery organization;
	private final EmployeeQuery employees;
	private final RosterProjector projector;
	private final Neo4jReader neo4j;
	private final Driver driver;
	private final ScopeCache scopeCache;
	private final PolicyQuery policyQuery;
	GraphReconciliationService(RosterQuery roster, OrganizationQuery organization, EmployeeQuery employees,
			RosterProjector projector, Neo4jReader neo4j, Driver driver, ScopeCache scopeCache, PolicyQuery policyQuery) {
		this.roster = roster; this.organization = organization; this.employees = employees; this.projector = projector;
		this.neo4j = neo4j; this.driver = driver; this.scopeCache = scopeCache; this.policyQuery = policyQuery;
	}

	@Scheduled(cron = "${crewlink.graph.reconcile-cron:0 15 2 * * *}", zone = "Asia/Ho_Chi_Minh")
	void nightly() {
		try {
			ReconcileReport report = reconcile();
			if (report.driftBefore() != 0) log.warn("Đối soát Neo4j: lệch {} trước khi sửa ({})", report.driftBefore(), report);
		}
		catch (GraphUnavailableException ex) {
			log.warn("Bỏ qua đối soát đêm vì Neo4j không khả dụng: {}", ex.getMessage());
		}
	}

	ReconcileReport reconcile() {
		Instant snapshotTime = Instant.now();
		long snapshotAt = GraphKeys.nanos(snapshotTime);
		RosterQuery.Snapshot rosterSnapshot = roster.snapshot();
		List<OrganizationQuery.OrgUnitState> units = organization.orgUnitSnapshot();
		List<OrganizationQuery.WorkSiteState> sites = organization.workSiteSnapshot();
		List<EmployeeQuery.AssignmentState> assignments = employees.assignmentSnapshot();
		List<OrganizationQuery.HeadSpan> heads = organization.headSnapshot();
		List<PolicyChanged> policies = policyQuery.snapshot();
		List<String> employeeIds = employees.employeeRefs().stream().map(e -> e.id().toString()).toList();

		Set<String> pgNodes = new HashSet<>(), pgEdges = new HashSet<>();
		rosterSnapshot.skills().forEach(x -> pgNodes.add("Skill:" + x.skillId()));
		rosterSnapshot.lines().forEach(x -> { pgNodes.add("Line:" + x.lineId());
			x.requirements().forEach(r -> pgEdges.add("REQUIRES:" + x.lineId() + ">" + r.skillId() + ">" + r.minLevel())); });
		rosterSnapshot.profiles().forEach(x -> x.levels().forEach((skill, level) -> pgEdges.add("HAS_SKILL:" + x.employeeId() + ">" + skill + ">" + level)));
		rosterSnapshot.slots().forEach(x -> { pgNodes.add("ShiftSlot:" + x.slotId()); x.memberIds().forEach(m -> pgEdges.add("ROSTERED:" + m + ">" + x.slotId())); });
		rosterSnapshot.wants().forEach(x -> pgEdges.add("WANTS_SWAP:" + x.employeeId() + ">" + x.slotId()));
		units.forEach(u -> { pgNodes.add("OrgUnit:" + u.id()); if (u.parentId() != null) pgEdges.add("PARENT_OF:" + u.parentId() + ">" + u.id()); });
		sites.forEach(w -> pgNodes.add("WorkSite:" + w.id()));
		heads.forEach(h -> pgEdges.add("MANAGES:" + h.headEmployeeId() + ">" + h.orgUnitId()));
		for (var a : assignments) {
			pgEdges.add("ASSIGNED_TO:" + a.employeeId() + ">" + a.orgUnitId() + ">" + a.assignmentId());
			if (a.workSiteId() != null) pgEdges.add("WORKS_AT:" + a.employeeId() + ">" + a.workSiteId());
			if (a.managerId() != null) pgEdges.add("REPORTS_TO:" + a.employeeId() + ">" + a.managerId());
			if (a.positionId() != null) pgEdges.add("HOLDS:" + a.employeeId() + ">" + a.positionId() + ">" + a.assignmentId());
		}
		for (PolicyChanged p : policies) {
			pgNodes.add("Policy:" + p.policyId());
			p.assignments().forEach(x -> pgEdges.add("APPLIES_TO:" + p.policyId() + ">" + x.targetId() + ">" + x.assignmentId()));
		}
		Set<String> neoNodes = keys(NODE_KEYS), neoEdges = keys(EDGE_KEYS);
		int orphans = neo4j.read(ORPHAN_EMPLOYEES, Map.of("ids", employeeIds, "snapshotAt", snapshotAt)).getFirst().get("c").asInt();
		int drift = symmetricDifference(pgNodes, neoNodes) + symmetricDifference(pgEdges, neoEdges) + orphans;
		if (drift != 0) log.info("Đối soát Neo4j lệch {}: node [{}], cạnh [{}], mồ côi {}", drift, sample(pgNodes, neoNodes), sample(pgEdges, neoEdges), orphans);

		projector.rebuild(rosterSnapshot, snapshotTime);
		rebuildPolicies(policies, snapshotTime);
		rebuildOrganization(units, sites, assignments, heads, employeeIds, snapshotTime);
		units.stream().map(OrganizationQuery.OrgUnitState::tenantId).distinct().forEach(scopeCache::invalidate); // cây/điều động có thể đã được sửa
		return new ReconcileReport(drift, pgNodes.size(), pgEdges.size(), neoNodes.size(), neoEdges.size(),
				keys(NODE_KEYS).size(), keys(EDGE_KEYS).size());
	}

	private void rebuildPolicies(List<PolicyChanged> policies, Instant snapshotTime) {
		try (Session session = driver.session()) {
			for (PolicyChanged p : policies) session.executeWriteWithoutResult(tx -> PolicyProjector.apply(tx, p));
			session.executeWriteWithoutResult(tx -> tx.run(PRUNE_POLICIES, Map.of("snapshotAt", GraphKeys.nanos(snapshotTime))));
		}
		catch (org.neo4j.driver.exceptions.ServiceUnavailableException | org.neo4j.driver.exceptions.SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}

	private Set<String> keys(String cypher) {
		Set<String> keys = new HashSet<>();
		for (Record r : neo4j.read(cypher, Map.of())) keys.add(r.get("k").asString());
		return keys;
	}
	/** Vài khóa lệch đầu tiên (+ chỉ có ở Postgres, − chỉ có ở Neo4j) để chẩn đoán. */
	private static String sample(Set<String> pg, Set<String> neo) {
		return java.util.stream.Stream.concat(pg.stream().filter(k -> !neo.contains(k)).map(k -> "+" + k),
				neo.stream().filter(k -> !pg.contains(k)).map(k -> "-" + k)).limit(8).collect(java.util.stream.Collectors.joining(", "));
	}
	private static int symmetricDifference(Set<String> a, Set<String> b) {
		int diff = 0;
		for (String k : a) if (!b.contains(k)) diff++;
		for (String k : b) if (!a.contains(k)) diff++;
		return diff;
	}

	/** Dựng lại event từ snapshot và áp bằng chính logic projector rồi dọn phần dư cũ hơn mốc snapshot. */
	private void rebuildOrganization(List<OrganizationQuery.OrgUnitState> units, List<OrganizationQuery.WorkSiteState> sites,
			List<EmployeeQuery.AssignmentState> assignments, List<OrganizationQuery.HeadSpan> heads, List<String> employeeIds,
			Instant snapshotTime) {
		// Giữ cả đơn vị chưa có phiên bản (chỉ là đích của điều động) để prune không xóa nhầm node cùng cạnh của chúng.
		List<String> orgIds = new ArrayList<>(organization.orgUnitIds().stream().map(UUID::toString).toList());
		try (Session session = driver.session()) {
			for (var u : units) {
				session.executeWriteWithoutResult(tx -> OrgUnitProjector.apply(tx, new OrgUnitChanged(u.id(), u.tenantId(), u.code(), null,
						u.parentId(), u.name(), u.headEmployeeId(), u.effectiveFrom(), u.effectiveTo(), snapshotTime)));
			}
			for (var w : sites) {
				orgIds.add(w.id().toString());
				session.executeWriteWithoutResult(tx -> OrgUnitProjector.apply(tx, new WorkSiteChanged(w.id(), w.tenantId(), w.name(),
						w.address(), w.lat(), w.lng(), w.radiusM(), w.status(), snapshotTime)));
			}
			// Lịch sử trưởng đơn vị cũ → mới (ngoài phiên bản mới nhất mà OrgUnitChanged ở trên đã áp).
			long headAt = GraphKeys.nanos(snapshotTime);
			for (var h : heads)
				session.executeWriteWithoutResult(tx -> OrgUnitProjector.manages(tx, h.tenantId().toString(), h.orgUnitId().toString(),
						h.headEmployeeId().toString(), h.effectiveFrom().toString(), h.effectiveTo() == null ? null : h.effectiveTo().toString(), headAt));
			// Lịch sử xếp cũ → mới: guard dùng <= nên bản ghi sau (mới hơn) ghi đè thuộc tính cạnh.
			for (var a : assignments)
				session.executeWriteWithoutResult(tx -> EmployeeAssignmentProjector.apply(tx, new EmployeeAssignmentChanged(a.assignmentId(),
						a.tenantId(), a.employeeId(), a.orgUnitId(), a.positionId(), a.workSiteId(), a.managerId(), a.assignmentType(),
						a.effectiveFrom(), a.effectiveTo(), snapshotTime)));
			long snapshotAt = GraphKeys.nanos(snapshotTime);
			session.executeWriteWithoutResult(tx -> {
				tx.run(PRUNE_ORG_EDGES, Map.of("snapshotAt", snapshotAt));
				tx.run(PRUNE_ORG_NODES, Map.of("ids", orgIds, "snapshotAt", snapshotAt));
				tx.run(PRUNE_EMPLOYEES, Map.of("ids", employeeIds, "snapshotAt", snapshotAt));
			});
		}
		catch (org.neo4j.driver.exceptions.ServiceUnavailableException | org.neo4j.driver.exceptions.SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}
}
