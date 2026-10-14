package vn.crewlink.catalog;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ngày lễ đang hoạt động trong danh mục tenant; không kiểm quyền, caller chịu trách nhiệm phạm vi. */
@Service
@Transactional(readOnly = true)
public class HolidayQuery {
	private final JdbcTemplate jdbc;
	public HolidayQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public Set<LocalDate> dates(UUID tenantId, LocalDate from, LocalDate to) {
		return Set.copyOf(jdbc.queryForList("SELECT holiday_date FROM catalog_items WHERE tenant_id = ? AND kind = 'HOLIDAY' "
				+ "AND active AND holiday_date BETWEEN ? AND ?", LocalDate.class, tenantId, from, to));
	}
}
