package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.payroll.FormulaChanged;

/**
 * Chiếu thành phần lương và phiên bản công thức: {@code (:FormulaVersion)-[:OF]->(:PayComponent)} và cạnh phụ thuộc
 * {@code (:PayComponent)-[:DEPENDS_ON]->(:PayComponent)} theo biến của phiên bản MỚI NHẤT (dùng phát hiện vòng lặp/phân tích tác động).
 * Cạnh dựng theo cả hai chiều (thành phần được tham chiếu có thể đến sau thành phần tham chiếu) và chỉ ghi khi
 * {@code version} không cũ hơn phiên bản đã chiếu, nên event của phiên bản cũ vừa đóng hiệu lực không làm lùi đồ thị.
 */
@Component
class PayrollProjector {
	/**
	 * Cạnh DEPENDS_ON được dựng từ cả hai phía bằng hai transaction độc lập (event của thành phần tham chiếu và của thành phần
	 * được tham chiếu). Hai transaction chạy đồng thời mỗi bên không thấy dữ liệu chưa commit của bên kia và cùng bỏ lỡ cạnh,
	 * nên ghi vào node khóa theo tenant ngay đầu transaction để tuần tự hóa chúng (khóa ghi giữ đến khi commit).
	 */
	private static final String TENANT_LOCK = """
			MERGE (g:GraphLock {id: $tenantId})
			SET g.version = coalesce(g.version, 0) + 1
			""";
	private static final String COMPONENT = """
			MERGE (c:PayComponent {tenantId: $tenantId, id: $componentId})
			WITH c WHERE coalesce(c.at, -1) <= $at
			SET c.code = $code, c.name = $name, c.kind = $kind, c.sortOrder = $sortOrder, c.at = $at
			""";
	private static final String VERSION = """
			MERGE (v:FormulaVersion {tenantId: $tenantId, id: $versionId})
			WITH v WHERE coalesce(v.at, -1) <= $at
			SET v.version = $version, v.formula = $formula, v.refs = $variables, v.effectiveFrom = $effectiveFrom,
			    v.effectiveTo = $effectiveTo, v.at = $at
			WITH v
			MERGE (c:PayComponent {tenantId: $tenantId, id: $componentId})
			MERGE (v)-[:OF]->(c)
			""";
	/** Dòng lương đã truy vết có thể được dựng trước khi event công thức này tới (hai event độc lập): nối USES_FORMULA khi phiên bản xuất hiện. */
	private static final String LINK_LINES = """
			MATCH (v:FormulaVersion {tenantId: $tenantId, id: $versionId})
			MATCH (pl:PayslipLine {tenantId: $tenantId, componentCode: $code, formulaVersion: $version})
			MERGE (pl)-[:USES_FORMULA]->(v)
			""";
	private static final String DEPENDS_ON = """
			MATCH (c:PayComponent {tenantId: $tenantId, id: $componentId})
			WHERE coalesce(c.version, 0) <= $version
			SET c.version = $version, c.refs = $variables
			WITH c
			OPTIONAL MATCH (c)-[old:DEPENDS_ON]->() DELETE old
			WITH DISTINCT c
			UNWIND $variables AS ref
			MATCH (d:PayComponent {tenantId: $tenantId, code: ref}) WHERE d <> c
			MERGE (c)-[:DEPENDS_ON]->(d)
			""";
	/** Biến hệ thống mà phiên bản mới nhất dùng: {@code (:PayComponent)-[:DEPENDS_ON]->(:Variable)}; cạnh cũ đã bị DEPENDS_ON ở trên xóa. */
	private static final String VARIABLES = """
			MATCH (c:PayComponent {tenantId: $tenantId, id: $componentId}) WHERE c.version = $version
			UNWIND $systemVariables AS code
			MERGE (v:Variable {tenantId: $tenantId, id: code})
			SET v.code = code, v.at = $at
			MERGE (c)-[:DEPENDS_ON]->(v)
			""";
	private static final String DEPENDED_BY = """
			MATCH (c:PayComponent {tenantId: $tenantId, id: $componentId})
			MATCH (o:PayComponent {tenantId: $tenantId}) WHERE $code IN o.refs AND o <> c
			MERGE (o)-[:DEPENDS_ON]->(c)
			""";
	private final Driver driver;
	PayrollProjector(Driver driver) { this.driver = driver; }

	@ApplicationModuleListener
	void on(FormulaChanged event) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
	}

	static void apply(TransactionContext tx, FormulaChanged e) {
		Map<String, Object> p = new HashMap<>();
		p.put("tenantId", e.tenantId().toString()); p.put("componentId", e.componentId().toString()); p.put("code", e.code());
		p.put("name", e.name()); p.put("kind", e.kind()); p.put("sortOrder", e.sortOrder()); p.put("systemVariables", e.systemVariables()); p.put("versionId", e.versionId().toString()); p.put("version", e.version());
		p.put("formula", e.formula()); p.put("variables", e.variables()); p.put("effectiveFrom", e.effectiveFrom().toString());
		p.put("effectiveTo", e.effectiveTo() == null ? null : e.effectiveTo().toString()); p.put("at", GraphKeys.nanos(e.occurredAt()));
		tx.run(TENANT_LOCK, p);
		tx.run(COMPONENT, p);
		tx.run(VERSION, p);
		tx.run(LINK_LINES, p);
		tx.run(DEPENDS_ON, p);
		tx.run(VARIABLES, p);
		tx.run(DEPENDED_BY, p);
	}
}
