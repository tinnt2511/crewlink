package vn.crewlink.salary;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Mức lương hiệu lực tại một ngày cho engine lương; không kiểm quyền — caller tự chịu trách nhiệm. */
@Service
@Transactional(readOnly = true)
public class SalaryQuery {
	private final JdbcTemplate jdbc;
	public SalaryQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public List<SalaryRecordView> effectiveAt(UUID tenantId, LocalDate date) {
		return jdbc.query("""
				SELECT id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, effective_to, reason
				FROM salary_records WHERE tenant_id = ? AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)
				""", (rs, n) -> new SalaryRecordView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
				rs.getObject(3, UUID.class), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getString(6),
				rs.getObject(7, LocalDate.class), rs.getObject(8, LocalDate.class), rs.getString(9)), tenantId, date, date);
	}
}
