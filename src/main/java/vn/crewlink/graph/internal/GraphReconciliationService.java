package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.Map;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.crewlink.roster.RosterQuery;

/**
 * Đối soát PostgreSQL → Neo4j cho dữ liệu roster: so số node/cạnh rồi áp lại snapshot Postgres (idempotent) và dọn phần dư.
 * <p>
 * Phạm vi hiện tại là Skill, Line, ShiftSlot, HAS_SKILL, REQUIRES, ROSTERED, WANTS_SWAP. Node OrgUnit/WorkSite/Employee
 * chưa đối soát vì module organization/employee chưa có API snapshot công khai (module graph không đọc bảng của module khác).
 */
@Service
class GraphReconciliationService {
	private static final Logger log = LoggerFactory.getLogger(GraphReconciliationService.class);
	private static final String NODES = "MATCH (n) WHERE (n:Skill OR n:Line OR n:ShiftSlot) AND n.at IS NOT NULL RETURN count(n) AS c";
	private static final String EDGES = """
			MATCH ()-[r]->() WHERE (type(r) IN ['HAS_SKILL', 'REQUIRES', 'ROSTERED'])
			   OR (type(r) = 'WANTS_SWAP' AND r.active = true)
			RETURN count(r) AS c
			""";
	private final RosterQuery roster;
	private final RosterProjector projector;
	private final Neo4jReader neo4j;
	GraphReconciliationService(RosterQuery roster, RosterProjector projector, Neo4jReader neo4j) {
		this.roster = roster; this.projector = projector; this.neo4j = neo4j;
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
		RosterQuery.Snapshot snapshot = roster.snapshot();
		int pgNodes = snapshot.skills().size() + snapshot.lines().size() + snapshot.slots().size();
		int pgEdges = snapshot.profiles().stream().mapToInt(p -> p.levels().size()).sum()
				+ snapshot.lines().stream().mapToInt(l -> l.requirements().size()).sum()
				+ snapshot.slots().stream().mapToInt(s -> s.memberIds().size()).sum() + snapshot.wants().size();
		int nodesBefore = count(NODES), edgesBefore = count(EDGES);
		projector.rebuild(snapshot, snapshotTime);
		return new ReconcileReport(Math.abs(pgNodes - nodesBefore) + Math.abs(pgEdges - edgesBefore), pgNodes, pgEdges,
				nodesBefore, edgesBefore, count(NODES), count(EDGES));
	}

	private int count(String cypher) {
		Record r = neo4j.read(cypher, Map.of()).getFirst();
		return r.get("c").asInt();
	}
}
