package vn.crewlink.catalog;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consumer phải xử lý danh sách trống như chưa có cấu hình, không tự suy ra mức pháp lý. */
@Service
public class LegalParameterQuery {
	private final JdbcTemplate jdbc;
	public LegalParameterQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Transactional(readOnly = true)
	public List<LegalParameterView> at(UUID tenantId, LocalDate date) {
		return jdbc.query("""
				SELECT id, tenant_id, code, region_code, bracket_from, bracket_to, value, unit,
				       effective_from, effective_to, legal_reference, source_url
				FROM legal_parameter_versions
				WHERE tenant_id = ? AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)
				ORDER BY code, region_code, bracket_from
				""", (rs, n) -> new LegalParameterView(
				rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
				rs.getString("code"), rs.getString("region_code"), rs.getBigDecimal("bracket_from"),
				rs.getBigDecimal("bracket_to"), rs.getBigDecimal("value"), rs.getString("unit"),
				rs.getObject("effective_from", LocalDate.class), rs.getObject("effective_to", LocalDate.class),
				rs.getString("legal_reference"), rs.getString("source_url")), tenantId, date, date);
	}
}
