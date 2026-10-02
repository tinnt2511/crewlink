package vn.crewlink.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

class CatalogIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired LegalParameterQuery query;
	private UUID tenantId;
	private String token;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "CAT-" + tenantId, "Công ty");
		for (String code : List.of(CatalogPermissions.CATALOG_READ, CatalogPermissions.CATALOG_WRITE,
				CatalogPermissions.LEGAL_PARAMETER_READ, CatalogPermissions.LEGAL_PARAMETER_WRITE)) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'catalog') ON CONFLICT (code) DO NOTHING",
				UUID.randomUUID(), code, code);
			UUID permissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permissionId);
		}
		token = login(HR, tenantId);
	}
	private String login(UUID role, UUID scopeId) {
		UUID user = UUID.randomUUID(); String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, role, scopeId, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) login.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	private String items() { return "/api/catalog/tenants/" + tenantId + "/items"; }
	private String legal() { return "/api/catalog/tenants/" + tenantId + "/legal-parameters"; }
	private Map<String, Object> item(String kind, String code) {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", kind); body.put("code", code); body.put("name", "Tên danh mục"); body.put("active", true);
		return body;
	}
	private Map<String, Object> rate(String code, String from, String value) {
		Map<String, Object> body = new HashMap<>();
		body.put("code", code); body.put("value", value); body.put("unit", "PERCENT");
		body.put("effectiveFrom", from); body.put("legalReference", "Văn bản đã duyệt");
		body.put("sourceUrl", "https://example.org/legal-source");
		return body;
	}

	@Test
	void managesCommonCatalogWithTypedHolidayAndShift() {
		var created = rest.postForEntity(items(), auth(item("CONTRACT_TYPE", "FIXED_TERM")), Map.class);
		assertThat(created.getStatusCode()).as("response: %s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		String id = (String) created.getBody().get("id");
		Map<String, Object> holiday = item("HOLIDAY", "NEW_YEAR"); holiday.put("holidayDate", "2027-01-01");
		assertThat(rest.postForEntity(items(), auth(holiday), Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		Map<String, Object> shift = item("WORK_SHIFT", "DAY");
		shift.put("shiftStart", "08:00:00"); shift.put("shiftEnd", "17:00:00");
		assertThat(rest.postForEntity(items(), auth(shift), Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(items() + "?kind=CONTRACT_TYPE", HttpMethod.GET, auth(null), List.class).getBody())
				.hasSize(1);
		Map<String, Object> changed = item("CONTRACT_TYPE", "FIXED_TERM"); changed.put("name", "Hợp đồng xác định thời hạn");
		changed.put("active", false);
		assertThat(rest.exchange(items() + "/" + id, HttpMethod.PUT, auth(changed), Map.class).getBody())
				.containsEntry("active", false).containsEntry("name", "Hợp đồng xác định thời hạn");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog_items WHERE tenant_id = ?", Integer.class, tenantId))
				.isEqualTo(3);
	}

	@Test
	void legalVersionsCloseOldRangeAndRejectOverlappingTaxBrackets() {
		String before = "2026-01-01", after = "2027-01-01";
		assertThat(rest.postForEntity(legal(), auth(rate("SOCIAL_INSURANCE_EMPLOYEE_RATE", before, "8.0")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.postForEntity(legal(), auth(rate("SOCIAL_INSURANCE_EMPLOYEE_RATE", after, "8.5")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(legal() + "?atDate=2026-06-01", HttpMethod.GET, auth(null), List.class).getBody())
				.hasSize(1);
		assertThat(query.at(tenantId, LocalDate.of(2026, 6, 1))).extracting(LegalParameterView::value)
				.containsExactly(new BigDecimal("8.0000"));
		assertThat(query.at(tenantId, LocalDate.of(2027, 6, 1))).extracting(LegalParameterView::value)
				.containsExactly(new BigDecimal("8.5000"));
		assertThat(jdbc.queryForObject("SELECT effective_to FROM legal_parameter_versions WHERE tenant_id = ? "
				+ "AND effective_from = ?", LocalDate.class, tenantId, LocalDate.of(2026, 1, 1)))
				.isEqualTo(LocalDate.of(2027, 1, 1));
		Map<String, Object> bracket = rate("PERSONAL_INCOME_TAX_BRACKET", "2027-01-01", "5");
		bracket.put("bracketFrom", "0"); bracket.put("bracketTo", "10000000");
		assertThat(rest.postForEntity(legal(), auth(bracket), Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		Map<String, Object> overlap = rate("PERSONAL_INCOME_TAX_BRACKET", "2027-01-01", "10");
		overlap.put("bracketFrom", "5000000"); overlap.put("bracketTo", "15000000");
		assertThat(rest.postForEntity(legal(), auth(overlap), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	void validatesCatalogAndLegalPayloadsAndScopes() {
		assertThat(rest.getForEntity(items(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(items(), auth(item("HOLIDAY", "MISSING_DATE")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		String id = (String) rest.postForEntity(items(), auth(item("LEAVE_TYPE", "ANNUAL")), Map.class).getBody().get("id");
		assertThat(rest.postForEntity(items(), auth(item("LEAVE_TYPE", "ANNUAL")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.exchange(items() + "/" + UUID.randomUUID(), HttpMethod.GET, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		Map<String, Object> changed = item("CONTRACT_TYPE", "OTHER");
		assertThat(rest.exchange(items() + "/" + id, HttpMethod.PUT, auth(changed), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		Map<String, Object> invalid = rate("REGIONAL_MINIMUM_WAGE", "2027-01-01", "1000");
		assertThat(rest.postForEntity(legal(), auth(invalid), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		token = login(EMPLOYEE_ROLE, tenantId);
		assertThat(rest.exchange(legal() + "?atDate=2027-01-01", HttpMethod.GET, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		token = login(HR, UUID.randomUUID());
		assertThat(rest.exchange(items(), HttpMethod.GET, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}
}
