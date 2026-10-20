package vn.crewlink.graph.internal;

/** Neo4j không dùng được; chỉ các truy vấn đồ thị bị ảnh hưởng, luồng chấm công/lương vẫn chạy (read model). */
class GraphUnavailableException extends RuntimeException {
	GraphUnavailableException(String message, Throwable cause) { super(message, cause); }
}
