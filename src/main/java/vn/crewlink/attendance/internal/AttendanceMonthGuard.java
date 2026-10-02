package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Serialize punch, lịch và chốt tháng trong cùng tenant để tránh ghi sau chốt. */
@Component
class AttendanceMonthGuard {
	private final JdbcTemplate jdbc;
	AttendanceMonthGuard(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	void lock(UUID tenantId, LocalDate date) {
		long key = tenantId.getMostSignificantBits() ^ tenantId.getLeastSignificantBits()
				^ ((long) date.getYear() << 16) ^ date.getMonthValue();
		jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> null, key);
	}
}
