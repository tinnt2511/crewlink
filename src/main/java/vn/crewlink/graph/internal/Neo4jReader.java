package vn.crewlink.graph.internal;

import vn.crewlink.graph.GraphUnavailableException;
import java.util.List;
import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.exceptions.Neo4jException;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.neo4j.driver.exceptions.SessionExpiredException;
import org.springframework.stereotype.Component;

/** Cửa duy nhất chạy truy vấn đọc Neo4j; chuyển lỗi kết nối thành {@link GraphUnavailableException} để degrade có kiểm soát. */
@Component
class Neo4jReader {
	private final Driver driver;
	Neo4jReader(Driver driver) { this.driver = driver; }

	List<Record> read(String cypher, Map<String, Object> params) {
		try (Session session = driver.session()) {
			return session.executeRead(tx -> tx.run(cypher, params).list());
		}
		catch (ServiceUnavailableException | SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
		catch (Neo4jException ex) {
			if (ex.code() != null && ex.code().startsWith("Neo.TransientError")) throw new GraphUnavailableException("Neo4j tạm thời lỗi", ex);
			throw ex;
		}
	}
}
