package vn.crewlink.graph.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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
	static final int MAX_RANGE_DAYS = 366;
	/** {@code from}/{@code to} chỉ có khi lọc theo ngày (cả hai đầu đều tính); lọc theo {@code windowMinutes} thì để null. */
	record SyncLatency(int windowMinutes, LocalDate from, LocalDate to, long completed, long incomplete, Double p50Seconds, Double p95Seconds, Double maxSeconds) {}
	private static final String SELECT = """
			SELECT count(*) FILTER (WHERE completion_date IS NOT NULL),
			       count(*) FILTER (WHERE completion_date IS NULL),
			       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM completion_date - publication_date)),
			       percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM completion_date - publication_date)),
			       max(extract(epoch FROM completion_date - publication_date))
			FROM event_publication
			WHERE listener_id LIKE 'vn.crewlink.graph.%' AND\s""";
	private final JdbcTemplate jdbc;
	SyncLatencyService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	private static Double seconds(java.math.BigDecimal value) { return value == null ? null : value.doubleValue(); }

	SyncLatency latency(int minutes) {
		if (minutes < 1 || minutes > 7 * 24 * 60) throw new IllegalArgumentException("minutes phải trong 1..10080");
		return jdbc.queryForObject(SELECT + "publication_date >= now() - make_interval(mins => ?)",
				(rs, n) -> map(rs, minutes, null, null), minutes);
	}

	/** Theo khoảng ngày [from, to] (tính cả ngày {@code to}, theo múi giờ máy chủ) thay cho cửa sổ "N phút gần nhất". */
	SyncLatency latency(LocalDate from, LocalDate to) {
		if (from == null || to == null) throw new IllegalArgumentException("Cần nhập cả from và to");
		if (to.isBefore(from)) throw new IllegalArgumentException("to phải sau hoặc bằng from");
		if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) throw new IllegalArgumentException("Khoảng ngày tối đa " + MAX_RANGE_DAYS + " ngày");
		ZoneId zone = ZoneId.systemDefault();
		Timestamp start = Timestamp.from(from.atStartOfDay(zone).toInstant()), end = Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant());
		int minutes = (int) ChronoUnit.MINUTES.between(from.atStartOfDay(zone), to.plusDays(1).atStartOfDay(zone));
		return jdbc.queryForObject(SELECT + "publication_date >= ? AND publication_date < ?", (rs, n) -> map(rs, minutes, from, to), start, end);
	}

	private static SyncLatency map(ResultSet rs, int minutes, LocalDate from, LocalDate to) throws SQLException {
		return new SyncLatency(minutes, from, to, rs.getLong(1), rs.getLong(2), seconds(rs.getBigDecimal(3)), seconds(rs.getBigDecimal(4)), seconds(rs.getBigDecimal(5)));
	}
}
