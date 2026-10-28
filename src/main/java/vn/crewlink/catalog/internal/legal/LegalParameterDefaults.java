package vn.crewlink.catalog.internal.legal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.organization.TenantCreated;

/** Seed tỷ lệ bảo hiểm mặc định cho tenant mới để bộ thành phần lương mẫu tính được ngay (xem migration V80). */
@Component
class LegalParameterDefaults {
	private final JdbcTemplate jdbc;
	LegalParameterDefaults(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	@ApplicationModuleListener
	void tenantCreated(TenantCreated event) {
		seed(event, LegalParameterCode.SOCIAL_INSURANCE_EMPLOYEE_RATE, 10.5,
				"Mặc định hệ thống: BHXH 8% + BHYT 1,5% + BHTN 1% (người lao động) - cần HR xác nhận");
		seed(event, LegalParameterCode.SOCIAL_INSURANCE_EMPLOYER_RATE, 21.5,
				"Mặc định hệ thống: BHXH 17,5% + BHYT 3% + BHTN 1% (doanh nghiệp) - cần HR xác nhận");
	}

	private void seed(TenantCreated event, LegalParameterCode code, double value, String reference) {
		jdbc.update("""
				INSERT INTO legal_parameter_versions (id, tenant_id, code, region_code, bracket_from, value, unit,
				                                      effective_from, legal_reference, source_url)
				SELECT gen_random_uuid(), ?, ?, '', -1, ?, 'PERCENT', DATE '2024-07-01', ?, 'https://thuvienphapluat.vn'
				WHERE NOT EXISTS (SELECT 1 FROM legal_parameter_versions WHERE tenant_id = ? AND code = ?)
				""", event.tenantId(), code.name(), value, reference, event.tenantId(), code.name());
	}
}
