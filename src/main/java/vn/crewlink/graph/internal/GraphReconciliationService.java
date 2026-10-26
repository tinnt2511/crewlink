package vn.crewlink.graph.internal;

import vn.crewlink.graph.GraphUnavailableException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.leave.LeaveQuery;
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.WorkSiteChanged;
import vn.crewlink.payroll.FormulaChanged;
import vn.crewlink.payroll.PayrollGraphSnapshot;
import vn.crewlink.policy.PolicyChanged;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.roster.RosterQuery;
import vn.crewlink.workflow.DelegationChanged;
import vn.crewlink.workflow.DelegationQuery;

/**
 * Đối soát PostgreSQL → Neo4j THEO TỪNG CÔNG TY: so tập khóa node/cạnh rồi áp lại snapshot Postgres (idempotent) và dọn phần dư.
 * Chạy theo từng tenant để snapshot nhỏ và một tenant lỗi/lệch không ảnh hưởng tenant khác (mọi truy vấn Neo4j đều lọc theo {@code tenantId}).
 * <p>
 * Phủ: Skill, Line, ShiftSlot, OrgUnit, WorkSite, Policy, PayComponent, FormulaVersion, Variable; cạnh HAS_SKILL, REQUIRES, ROSTERED, WANTS_SWAP (active),
 * PARENT_OF, MANAGES, ASSIGNED_TO, WORKS_AT, REPORTS_TO, HOLDS, APPLIES_TO, OF, DEPENDS_ON, DELEGATES_TO (kèm trạng thái thu hồi), ON_LEAVE (đang hiệu lực);
 * node Employee mồ côi; đồ thị truy vết dòng lương của các kỳ đã khóa; nhóm và sự kiện ({@link SocialReconciler}).
 * <p>
 * Đồ thị truy vết: so số dòng phiếu lương của từng kỳ khóa giữa Postgres và Neo4j; kỳ thiếu dòng được dựng lại (cũng là cách backfill kỳ khóa trước khi có
 * tính năng). Phần dư của đồ thị truy vết chỉ được đếm là lệch, KHÔNG tự xóa (node truy vết không có {@code at} để phân biệt với thứ vừa được dựng lúc khóa kỳ).
 * Các tầng sâu hơn (ngày công, log, đơn) được dựng lại cùng với kỳ, không so từng khóa.
 * <p>
 * Phần dư khác chỉ bị xóa khi {@code at} cũ hơn mốc snapshot, nên thứ do event mới hơn tạo ra trong lúc đối soát không bị xóa nhầm.
 */
@Service
class GraphReconciliationService {
	private static final Logger log = LoggerFactory.getLogger(GraphReconciliationService.class);
	/** Khóa định danh node/cạnh của MỘT tenant trong Neo4j; cùng định dạng với khóa dựng từ snapshot Postgres để so sánh tập (không bù trừ số lượng). */
	private static final String NODE_KEYS = """
			MATCH (n) WHERE (n:Skill OR n:Line OR n:ShiftSlot OR n:OrgUnit OR n:WorkSite OR n:Policy OR n:PayComponent OR n:FormulaVersion OR n:Variable)
			  AND n.tenantId = $tenantId AND n.at IS NOT NULL
			RETURN head(labels(n)) + ':' + n.id AS k
			""";
	private static final String EDGE_KEYS = """
			MATCH (a)-[r]->(b) WHERE a.tenantId = $tenantId AND (type(r) IN ['ROSTERED', 'WORKS_AT', 'REPORTS_TO', 'OF', 'DEPENDS_ON']
			   OR (type(r) = 'WANTS_SWAP' AND r.active = true) OR (type(r) = 'ON_LEAVE' AND r.active = true))
			RETURN type(r) + ':' + a.id + '>' + b.id AS k
			UNION ALL
			MATCH (a)-[r:PARENT_OF]->(b) WHERE a.tenantId = $tenantId RETURN 'PARENT_OF:' + a.id + '>' + b.id + '>' + coalesce(r.versionId, '') AS k
			UNION ALL
			MATCH (a)-[r:MANAGES]->(b) WHERE a.tenantId = $tenantId RETURN 'MANAGES:' + a.id + '>' + b.id + '>' + coalesce(r.versionId, '') AS k
			UNION ALL
			MATCH (a)-[r:ASSIGNED_TO]->(b) WHERE a.tenantId = $tenantId RETURN 'ASSIGNED_TO:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:HOLDS]->(b) WHERE a.tenantId = $tenantId RETURN 'HOLDS:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:APPLIES_TO]->(b) WHERE a.tenantId = $tenantId RETURN 'APPLIES_TO:' + a.id + '>' + b.id + '>' + coalesce(r.assignmentId, '') AS k
			UNION ALL
			MATCH (a)-[r:DELEGATES_TO]->(b) WHERE a.tenantId = $tenantId
			RETURN 'DELEGATES_TO:' + a.id + '>' + b.id + '>' + coalesce(r.delegationId, '') + '>' + toString(r.active) AS k
			UNION ALL
			MATCH (a)-[r:HAS_SKILL]->(b) WHERE a.tenantId = $tenantId RETURN 'HAS_SKILL:' + a.id + '>' + b.id + '>' + toString(r.level) AS k
			UNION ALL
			MATCH (a)-[r:REQUIRES]->(b) WHERE a.tenantId = $tenantId RETURN 'REQUIRES:' + a.id + '>' + b.id + '>' + toString(r.minLevel) AS k
			""";
	private static final String LINEAGE_COUNTS = """
			MATCH (pl:PayslipLine {tenantId: $tenantId})-[:IN_RUN]->(r:PayrollRun) RETURN r.id AS run, count(pl) AS c
			""";
	private static final String ORPHAN_EMPLOYEES = """
			MATCH (e:Employee {tenantId: $tenantId}) WHERE NOT e.id IN $ids AND coalesce(e.at, -1) < $snapshotAt
			RETURN count(e) AS c
			""";
	private static final String PRUNE_ORG_NODES = """
			MATCH (n) WHERE (n:OrgUnit OR n:WorkSite) AND n.tenantId = $tenantId AND NOT n.id IN $ids AND coalesce(n.at, -1) < $snapshotAt
			DETACH DELETE n
			""";
	private static final String PRUNE_STALE_NODES = """
			MATCH (n) WHERE (n:Policy OR n:PayComponent OR n:FormulaVersion OR n:Variable) AND n.tenantId = $tenantId AND coalesce(n.at, -1) < $snapshotAt
			DETACH DELETE n
			""";
	private static final String PRUNE_EMPLOYEES = """
			MATCH (e:Employee {tenantId: $tenantId}) WHERE NOT e.id IN $ids AND coalesce(e.at, -1) < $snapshotAt
			DETACH DELETE e
			""";
	private static final String PRUNE_ORG_EDGES = """
			MATCH (a {tenantId: $tenantId})-[r]->() WHERE type(r) IN ['PARENT_OF', 'ASSIGNED_TO', 'WORKS_AT', 'REPORTS_TO', 'MANAGES', 'HOLDS']
			  AND coalesce(r.at, -1) < $snapshotAt
			DELETE r
			""";
	/** Ủy quyền không còn trong Postgres; kỳ nghỉ đang hiệu lực không còn được duyệt (cạnh bị bỏ, tombstone active=false giữ nguyên). */
	private static final String PRUNE_PEOPLE_EDGES = """
			MATCH (a:Employee {tenantId: $tenantId})-[r]->() WHERE (type(r) = 'DELEGATES_TO' OR (type(r) = 'ON_LEAVE' AND r.active = true))
			  AND coalesce(r.at, -1) < $snapshotAt
			DELETE r
			""";
	private static final String PRUNE_LEAVE_PERIODS = """
			MATCH (p:LeavePeriod {tenantId: $tenantId}) WHERE NOT ()-[:ON_LEAVE]->(p) DELETE p
			""";
	private final RosterQuery roster;
	private final OrganizationQuery organization;
	private final EmployeeQuery employees;
	private final RosterProjector projector;
	private final Neo4jReader neo4j;
	private final Driver driver;
	private final ScopeCache scopeCache;
	private final PolicyQuery policyQuery;
	private final PayrollGraphSnapshot payroll;
	private final DelegationQuery delegations;
	private final LeaveQuery leave;
	private final UserDirectory users;
	private final LineageProjector lineage;
	private final SocialReconciler social;
	private final FraudReconciler fraud;
	GraphReconciliationService(RosterQuery roster, OrganizationQuery organization, EmployeeQuery employees, RosterProjector projector, Neo4jReader neo4j,
			Driver driver, ScopeCache scopeCache, PolicyQuery policyQuery, PayrollGraphSnapshot payroll, DelegationQuery delegations, LeaveQuery leave,
			UserDirectory users, LineageProjector lineage, SocialReconciler social, FraudReconciler fraud) {
		this.roster = roster; this.organization = organization; this.employees = employees; this.projector = projector; this.neo4j = neo4j;
		this.driver = driver; this.scopeCache = scopeCache; this.policyQuery = policyQuery; this.payroll = payroll; this.delegations = delegations;
		this.leave = leave; this.users = users; this.lineage = lineage; this.social = social; this.fraud = fraud;
	}

	/** Mỗi đêm đối soát tuần tự từng công ty; lỗi của một công ty được ghi nhận và không chặn các công ty còn lại. */
	@Scheduled(cron = "${crewlink.graph.reconcile-cron:0 15 2 * * *}", zone = "Asia/Ho_Chi_Minh")
	void nightly() {
		int failed = 0;
		for (UUID tenant : organization.tenantIds()) {
			try {
				ReconcileReport report = reconcile(tenant);
				if (report.driftBefore() != 0) log.warn("Đối soát Neo4j công ty {}: lệch {} trước khi sửa ({})", tenant, report.driftBefore(), report);
			}
			catch (GraphUnavailableException ex) {
				log.warn("Dừng đối soát đêm vì Neo4j không khả dụng: {}", ex.getMessage());
				return;
			}
			catch (RuntimeException ex) {
				failed++;
				log.error("Đối soát Neo4j công ty {} lỗi (bỏ qua, tiếp tục công ty khác)", tenant, ex);
			}
		}
		if (failed > 0) log.error("Đối soát đêm: {} công ty lỗi", failed);
	}

	/** Mọi công ty, tuần tự; báo cáo tổng kèm báo cáo từng công ty. */
	ReconcileReport reconcileAll() {
		List<ReconcileReport> reports = new ArrayList<>();
		for (UUID tenant : organization.tenantIds()) reports.add(reconcile(tenant));
		return new ReconcileReport(null, reports.stream().mapToInt(ReconcileReport::driftBefore).sum(), reports.stream().mapToInt(ReconcileReport::postgresNodes).sum(),
				reports.stream().mapToInt(ReconcileReport::postgresEdges).sum(), reports.stream().mapToInt(ReconcileReport::neo4jNodesBefore).sum(),
				reports.stream().mapToInt(ReconcileReport::neo4jEdgesBefore).sum(), reports.stream().mapToInt(ReconcileReport::neo4jNodesAfter).sum(),
				reports.stream().mapToInt(ReconcileReport::neo4jEdgesAfter).sum(), reports.stream().mapToInt(ReconcileReport::rebuiltRuns).sum(), reports);
	}

	ReconcileReport reconcile(UUID tenantId) {
		Instant snapshotTime = Instant.now();
		long snapshotAt = GraphKeys.nanos(snapshotTime);
		String tenant = tenantId.toString();
		Map<String, Object> params = Map.of("tenantId", tenant);
		RosterQuery.Snapshot rosterSnapshot = roster.snapshot(tenantId);
		List<OrganizationQuery.OrgUnitVersionState> versions = organization.orgUnitVersionSnapshot(tenantId);
		List<OrganizationQuery.WorkSiteState> sites = organization.workSiteSnapshot(tenantId);
		List<EmployeeQuery.AssignmentState> assignments = employees.assignmentSnapshot(tenantId);
		List<PolicyChanged> policies = policyQuery.snapshot(tenantId);
		List<FormulaChanged> formulas = payroll.formulas(tenantId);
		List<DelegationChanged> delegationEvents = delegations.snapshot(tenantId);
		List<LeaveDecided> absences = leave.absenceSnapshot(tenantId);
		Map<UUID, Integer> pgRunLines = payroll.lockedRunLineCounts(tenantId);
		List<String> employeeIds = employees.employeeRefs(tenantId).stream().map(e -> e.id().toString()).toList();
		List<String> allOrgIds = new ArrayList<>(organization.orgUnitIds(tenantId).stream().map(UUID::toString).toList());
		sites.forEach(w -> allOrgIds.add(w.id().toString()));

		Set<String> pgNodes = new HashSet<>(), pgEdges = new HashSet<>();
		rosterSnapshot.skills().forEach(x -> pgNodes.add("Skill:" + x.skillId()));
		rosterSnapshot.lines().forEach(x -> { pgNodes.add("Line:" + x.lineId());
			x.requirements().forEach(r -> pgEdges.add("REQUIRES:" + x.lineId() + ">" + r.skillId() + ">" + r.minLevel())); });
		rosterSnapshot.profiles().forEach(x -> x.levels().forEach((skill, level) -> pgEdges.add("HAS_SKILL:" + x.employeeId() + ">" + skill + ">" + level)));
		rosterSnapshot.slots().forEach(x -> { pgNodes.add("ShiftSlot:" + x.slotId()); x.memberIds().forEach(m -> pgEdges.add("ROSTERED:" + m + ">" + x.slotId())); });
		rosterSnapshot.wants().forEach(x -> pgEdges.add("WANTS_SWAP:" + x.employeeId() + ">" + x.slotId()));
		// Cây theo hiệu lực: mỗi phiên bản đơn vị một cạnh cha và (nếu có) một cạnh trưởng, khóa theo versionId.
		for (var v : versions) {
			pgNodes.add("OrgUnit:" + v.unitId());
			if (v.parentId() != null) pgEdges.add("PARENT_OF:" + v.parentId() + ">" + v.unitId() + ">" + v.versionId());
			if (v.headEmployeeId() != null) pgEdges.add("MANAGES:" + v.headEmployeeId() + ">" + v.unitId() + ">" + v.versionId());
		}
		sites.forEach(w -> pgNodes.add("WorkSite:" + w.id()));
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
		expectFormulas(formulas, pgNodes, pgEdges);
		Map<UUID, UUID> employeeOfUser = users.employeesOfUsers(delegationEvents.stream()
				.flatMap(d -> java.util.stream.Stream.of(d.principalUserId(), d.delegateUserId())).collect(Collectors.toSet()));
		for (DelegationChanged d : delegationEvents) {
			UUID principal = employeeOfUser.get(d.principalUserId()), delegate = employeeOfUser.get(d.delegateUserId());
			if (principal != null && delegate != null) pgEdges.add("DELEGATES_TO:" + principal + ">" + delegate + ">" + d.delegationId() + ">" + !d.revoked());
		}
		absences.forEach(l -> pgEdges.add("ON_LEAVE:" + l.employeeId() + ">" + l.kind() + "|" + l.startDate() + "|" + l.endDate()));

		Set<String> neoNodes = keys(NODE_KEYS, params), neoEdges = keys(EDGE_KEYS, params);
		int orphans = neo4j.read(ORPHAN_EMPLOYEES, Map.of("tenantId", tenant, "ids", employeeIds, "snapshotAt", snapshotAt)).getFirst().get("c").asInt();
		Map<UUID, Integer> neoRunLines = new HashMap<>();
		for (Record r : neo4j.read(LINEAGE_COUNTS, params)) neoRunLines.put(UUID.fromString(r.get("run").asString()), r.get("c").asInt());
		List<UUID> runsToRebuild = new ArrayList<>();
		int lineageDrift = 0;
		for (var e : pgRunLines.entrySet()) {
			int neo = neoRunLines.getOrDefault(e.getKey(), 0);
			lineageDrift += Math.abs(e.getValue() - neo);
			if (neo < e.getValue()) runsToRebuild.add(e.getKey());
		}
		for (var e : neoRunLines.entrySet()) if (!pgRunLines.containsKey(e.getKey())) lineageDrift += e.getValue(); // phần dư: chỉ đếm, không tự xóa
		int drift = symmetricDifference(pgNodes, neoNodes) + symmetricDifference(pgEdges, neoEdges) + orphans + lineageDrift;
		if (drift != 0) log.info("Đối soát Neo4j công ty {} lệch {}: node [{}], cạnh [{}], mồ côi {}, truy vết {}", tenant, drift, sample(pgNodes, neoNodes),
				sample(pgEdges, neoEdges), orphans, lineageDrift);

		projector.rebuild(tenantId, rosterSnapshot, snapshotTime);
		rebuildPolicies(tenantId, policies);
		rebuildOrganization(tenantId, versions, sites, assignments, employeeIds, allOrgIds, snapshotTime);
		rebuildPayrollAndPeople(tenantId, formulas, delegationEvents, employeeOfUser, absences, snapshotTime);
		for (UUID run : runsToRebuild) lineage.rebuildRun(tenantId, run);
		scopeCache.invalidate(tenantId); // cây/điều động có thể đã được sửa
		drift += social.reconcile(tenantId); // nhóm (MEMBER_OF) và sự kiện (ATTENDS, HOSTS)
		drift += fraud.reconcile(tenantId); // thiết bị/kiosk đã chấm (PUNCHED, PUNCHED_AT)
		return new ReconcileReport(tenantId, drift, pgNodes.size(), pgEdges.size(), neoNodes.size(), neoEdges.size(),
				keys(NODE_KEYS, params).size(), keys(EDGE_KEYS, params).size(), runsToRebuild.size(), List.of());
	}

	/** Thành phần, từng phiên bản, cạnh OF; cạnh DEPENDS_ON và nút Variable chỉ theo phiên bản MỚI NHẤT của mỗi thành phần (đúng như projector). */
	private static void expectFormulas(List<FormulaChanged> formulas, Set<String> nodes, Set<String> edges) {
		Map<UUID, FormulaChanged> latest = new HashMap<>();
		Map<String, UUID> idOfCode = new HashMap<>();
		for (FormulaChanged f : formulas) {
			nodes.add("PayComponent:" + f.componentId()); nodes.add("FormulaVersion:" + f.versionId());
			edges.add("OF:" + f.versionId() + ">" + f.componentId());
			idOfCode.put(f.code(), f.componentId());
			latest.merge(f.componentId(), f, (a, b) -> a.version() >= b.version() ? a : b);
		}
		for (FormulaChanged f : latest.values()) {
			for (String variable : f.variables()) {
				UUID target = idOfCode.get(variable);
				if (target != null && !target.equals(f.componentId())) edges.add("DEPENDS_ON:" + f.componentId() + ">" + target);
			}
			for (String variable : f.systemVariables()) { nodes.add("Variable:" + variable); edges.add("DEPENDS_ON:" + f.componentId() + ">" + variable); }
		}
	}

	private void rebuildPolicies(UUID tenantId, List<PolicyChanged> policies) {
		try (Session session = driver.session()) {
			for (PolicyChanged p : policies) session.executeWriteWithoutResult(tx -> PolicyProjector.apply(tx, p));
		}
		catch (org.neo4j.driver.exceptions.ServiceUnavailableException | org.neo4j.driver.exceptions.SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}

	/** Công thức → ủy quyền → kỳ nghỉ: áp snapshot bằng chính logic projector (theo thứ tự phiên bản) rồi dọn phần dư cũ hơn mốc snapshot. */
	private void rebuildPayrollAndPeople(UUID tenantId, List<FormulaChanged> formulas, List<DelegationChanged> delegationEvents, Map<UUID, UUID> employeeOfUser,
			List<LeaveDecided> absences, Instant snapshotTime) {
		long snapshotAt = GraphKeys.nanos(snapshotTime);
		try (Session session = driver.session()) {
			for (FormulaChanged f : formulas) session.executeWriteWithoutResult(tx -> PayrollProjector.apply(tx, f));
			for (DelegationChanged d : delegationEvents) {
				UUID principal = employeeOfUser.get(d.principalUserId()), delegate = employeeOfUser.get(d.delegateUserId());
				if (principal != null && delegate != null)
					session.executeWriteWithoutResult(tx -> DelegationProjector.apply(tx, new DelegationChanged(d.tenantId(), d.delegationId(), d.principalUserId(),
							d.delegateUserId(), d.effectiveFrom(), d.effectiveTo(), d.revoked(), snapshotTime), principal, delegate));
			}
			for (LeaveDecided l : absences)
				session.executeWriteWithoutResult(tx -> LeaveProjector.apply(tx, new LeaveDecided(l.tenantId(), l.employeeId(), l.kind(), l.startDate(), l.endDate(), l.outcome(), snapshotTime)));
			Map<String, Object> p = Map.of("tenantId", tenantId.toString(), "snapshotAt", snapshotAt);
			session.executeWriteWithoutResult(tx -> { tx.run(PRUNE_STALE_NODES, p); tx.run(PRUNE_PEOPLE_EDGES, p); tx.run(PRUNE_LEAVE_PERIODS, Map.of("tenantId", tenantId.toString())); });
		}
		catch (org.neo4j.driver.exceptions.ServiceUnavailableException | org.neo4j.driver.exceptions.SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}

	private Set<String> keys(String cypher, Map<String, Object> params) {
		Set<String> keys = new HashSet<>();
		for (Record r : neo4j.read(cypher, params)) keys.add(r.get("k").asString());
		return keys;
	}
	/** Vài khóa lệch đầu tiên (+ chỉ có ở Postgres, − chỉ có ở Neo4j) để chẩn đoán. */
	private static String sample(Set<String> pg, Set<String> neo) {
		return java.util.stream.Stream.concat(pg.stream().filter(k -> !neo.contains(k)).map(k -> "+" + k),
				neo.stream().filter(k -> !pg.contains(k)).map(k -> "-" + k)).limit(8).collect(Collectors.joining(", "));
	}
	private static int symmetricDifference(Set<String> a, Set<String> b) {
		int diff = 0;
		for (String k : a) if (!b.contains(k)) diff++;
		for (String k : b) if (!a.contains(k)) diff++;
		return diff;
	}

	/** Dựng lại event từ snapshot và áp bằng chính logic projector rồi dọn phần dư cũ hơn mốc snapshot. */
	private void rebuildOrganization(UUID tenantId, List<OrganizationQuery.OrgUnitVersionState> versions, List<OrganizationQuery.WorkSiteState> sites,
			List<EmployeeQuery.AssignmentState> assignments, List<String> employeeIds, List<String> orgIds, Instant snapshotTime) {
		try (Session session = driver.session()) {
			// Toàn bộ lịch sử phiên bản cũ → mới (cùng một mốc `at`, nên phiên bản mới nhất ghi đè thuộc tính node; cạnh cha/trưởng mỗi phiên bản một cạnh).
			for (var v : versions) {
				session.executeWriteWithoutResult(tx -> OrgUnitProjector.apply(tx, new OrgUnitChanged(v.unitId(), v.tenantId(), v.code(), v.versionId(),
						v.parentId(), v.name(), v.headEmployeeId(), v.effectiveFrom(), v.effectiveTo(), snapshotTime)));
			}
			for (var w : sites) {
				session.executeWriteWithoutResult(tx -> OrgUnitProjector.apply(tx, new WorkSiteChanged(w.id(), w.tenantId(), w.name(),
						w.address(), w.lat(), w.lng(), w.radiusM(), w.status(), snapshotTime)));
			}
			// Lịch sử xếp cũ → mới: guard dùng <= nên bản ghi sau (mới hơn) ghi đè thuộc tính cạnh.
			for (var a : assignments.stream().sorted(java.util.Comparator.comparing(EmployeeQuery.AssignmentState::canceled).reversed()
					.thenComparing(EmployeeQuery.AssignmentState::effectiveFrom)).toList())
				session.executeWriteWithoutResult(tx -> EmployeeAssignmentProjector.apply(tx, new EmployeeAssignmentChanged(a.assignmentId(),
						a.tenantId(), a.employeeId(), a.orgUnitId(), a.positionId(), a.workSiteId(), a.managerId(), a.assignmentType(),
						a.effectiveFrom(), a.effectiveTo(), a.canceled(), snapshotTime)));
			long snapshotAt = GraphKeys.nanos(snapshotTime);
			String tenant = tenantId.toString();
			session.executeWriteWithoutResult(tx -> {
				tx.run(PRUNE_ORG_EDGES, Map.of("tenantId", tenant, "snapshotAt", snapshotAt));
				tx.run(PRUNE_ORG_NODES, Map.of("tenantId", tenant, "ids", orgIds, "snapshotAt", snapshotAt));
				tx.run(PRUNE_EMPLOYEES, Map.of("tenantId", tenant, "ids", employeeIds, "snapshotAt", snapshotAt));
			});
		}
		catch (org.neo4j.driver.exceptions.ServiceUnavailableException | org.neo4j.driver.exceptions.SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}
}
