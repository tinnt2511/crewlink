package vn.crewlink.graph;

/**
 * Neo4j không dùng được. Chỉ các truy vấn đồ thị bị ảnh hưởng, luồng chấm công/tính lương vẫn chạy (read model).
 * Bên gọi {@link ScopeQuery} phải coi đây là "không xác định được phạm vi" và từ chối, không được cấp quyền rộng.
 */
public class GraphUnavailableException extends RuntimeException {
	public GraphUnavailableException(String message, Throwable cause) { super(message, cause); }
}
