package vn.crewlink.graph.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Độ trễ đồng bộ Postgres → Neo4j đo từ bảng outbox {@code event_publication} của Spring Modulith:
 * (completion_date − publication_date) của các listener thuộc module graph. Chỉ tính publication đã hoàn tất;
 * publication chưa hoàn tất (đang chờ/đang retry) được đếm riêng để không bị bỏ sót khỏi số liệu.
 */
@Service
@Transactional(readOnly = true)
class SyncLatencyService {
	record SyncLatency(int windowMinutes, long completed, long incomplete, Double p50Seconds, Double p95Seconds, Double maxSeconds) {}
	private final JdbcTemplate jdbc;
	SyncLatencyService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	private static Double seconds(java.math.BigDecimal value) { return value == null ? null : value.doubleValue(); }

	SyncLatency latency(int minutes) {
		if (minutes < 1 || minutes > 7 * 24 * 60) throw new IllegalArgumentException("minutes phải trong 1..10080");
		return jdbc.queryForObject("""
				SELECT count(*) FILTER (WHERE completion_date IS NOT NULL),
				       count(*) FILTER (WHERE completion_date IS NULL),
				       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM completion_date - publication_date)),
				       percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM completion_date - publication_date)),
				       max(extract(epoch FROM completion_date - publication_date))
				FROM event_publication
				WHERE listener_id LIKE 'vn.crewlink.graph.%' AND publication_date >= now() - make_interval(mins => ?)
				""", (rs, n) -> new SyncLatency(minutes, rs.getLong(1), rs.getLong(2), seconds(rs.getBigDecimal(3)), seconds(rs.getBigDecimal(4)),
				seconds(rs.getBigDecimal(5))), minutes);
	}
}
