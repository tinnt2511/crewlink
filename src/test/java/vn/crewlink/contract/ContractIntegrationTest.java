package vn.crewlink.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import vn.crewlink.platform.SettingService;
import vn.crewlink.support.AbstractIntegrationTest;

class ContractIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired SettingService settings;
	@Autowired ApplicationContext context;
	private UUID tenant;
	private UUID employee;
	private String token;
	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "CTR-" + tenant, "Công ty Hòa Bình");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn Văn A', ?, 'ACTIVE')",
				employee, tenant, LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"CONTRACT_READ", "CONTRACT_WRITE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'contract') ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		UUID user = UUID.randomUUID(); String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	private String path() { return "/api/contracts/tenants/" + tenant; }
	@Test void createsVersionedTemplateAndPrivateDocxBoundToEmployeeContract() throws Exception {
		String body = "HỢP ĐỒNG LAO ĐỘNG\nBên A: ${tenantName}\nBên B: ${employeeName} (${employeeCode})\nTừ ${effectiveFrom} đến ${effectiveTo}";
		var template = rest.postForEntity(path() + "/templates", auth(Map.of("code", "LABOUR", "name", "Mẫu lao động", "body", body)), Map.class);
		assertThat(template.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var template2 = rest.postForEntity(path() + "/templates", auth(Map.of("code", "LABOUR", "name", "Mẫu mới", "body", body)), Map.class);
		assertThat(template2.getBody().get("version")).isEqualTo(2);
		var document = rest.postForEntity(path() + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", "2026-11-01",
				"effectiveTo", "2027-10-31")), Map.class);
		assertThat(document.getStatusCode()).as("%s", document.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(document.getBody().get("status")).isEqualTo("DRAFT");
		UUID contractId = UUID.fromString((String) document.getBody().get("id"));
		UUID fileId = UUID.fromString((String) document.getBody().get("generatedFileId"));
		assertThat(jdbc.queryForObject("SELECT owner_record_id FROM stored_files WHERE id = ?", UUID.class, fileId))
				.isEqualTo(contractId);
		var url = rest.exchange("/api/storage/files/" + fileId + "/signed-url?ttlMinutes=5",
				HttpMethod.GET, auth(null), Map.class);
		assertThat(url.getStatusCode()).isEqualTo(HttpStatus.OK);
		String link = (String) url.getBody().get("signedUrl");
		byte[] content = rest.getForEntity(link.substring(link.indexOf("/api/storage/files/signed/")), byte[].class).getBody();
		try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(content))) {
			String text = docx.getParagraphs().stream().map(p -> p.getText()).reduce("", (a, b) -> a + b);
			assertThat(text).contains("Nguyễn Văn A", "Công ty Hòa Bình", "2026-11-01");
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE aggregate_type = 'CONTRACT' AND aggregate_id = ?",
				Integer.class, contractId)).isEqualTo(1);
	}
	@Test void rejectsUnknownPlaceholderAndUnauthorizedAccess() {
		assertThat(rest.getForEntity(path() + "/templates", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		var template = rest.postForEntity(path() + "/templates", auth(Map.of("code", "BAD", "name", "Lỗi", "body", "${unknown}")), Map.class);
		assertThat(template.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var document = rest.postForEntity(path() + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", "2026-11-01")), Map.class);
		assertThat(document.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(path() + "/documents/" + UUID.randomUUID(), HttpMethod.GET,
				auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}
	@Test void createsExpiryAlertOnceForSignedContractWithinTenantWarningWindow() {
		String body = "Hợp đồng ${employeeName}";
		var template = rest.postForEntity(path() + "/templates", auth(Map.of("code", "EXPIRY", "name", "Mẫu hạn", "body", body)), Map.class);
		assertThat(template.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		LocalDate end = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(12);
		var document = rest.postForEntity(path() + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", LocalDate.now().toString(),
				"effectiveTo", end.toString())), Map.class);
		assertThat(document.getStatusCode()).as("%s", document.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID contractId = UUID.fromString((String) document.getBody().get("id"));
		jdbc.update("UPDATE contract_documents SET status = 'SIGNED' WHERE id = ?", contractId);
		settings.setTenantSetting(tenant, ContractSettings.EXPIRY_WARNING_DAYS, 15);
		ReflectionTestUtils.invokeMethod(context.getBean("contractService"), "scanExpiry");
		ReflectionTestUtils.invokeMethod(context.getBean("contractService"), "scanExpiry");
		var alerts = rest.exchange(path() + "/expiry-alerts", HttpMethod.GET, auth(null), java.util.List.class);
		assertThat(alerts.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(alerts.getBody()).hasSize(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM contract_expiry_alerts WHERE contract_id = ?",
				Integer.class, contractId)).isEqualTo(1);
	}
	@Test void draftContractGetsExpiryAlertAndCanBeActivatedManually() {
		var template = rest.postForEntity(path() + "/templates", auth(Map.of("code", "MANUAL", "name", "Mẫu ký tay", "body", "HĐ ${employeeName}")), Map.class);
		assertThat(template.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		LocalDate end = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
		var document = rest.postForEntity(path() + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", LocalDate.now().toString(),
				"effectiveTo", end.toString())), Map.class);
		assertThat(document.getStatusCode()).as("%s", document.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(document.getBody()).containsEntry("status", "DRAFT");
		String id = (String) document.getBody().get("id");
		settings.setTenantSetting(tenant, ContractSettings.EXPIRY_WARNING_DAYS, 15);
		ReflectionTestUtils.invokeMethod(context.getBean("contractService"), "scanExpiry");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM contract_expiry_alerts WHERE contract_id = ?",
				Integer.class, UUID.fromString(id))).isEqualTo(1);
		var activated = rest.postForEntity(path() + "/documents/" + id + "/manual-signature", auth(null), Map.class);
		assertThat(activated.getStatusCode()).as("%s", activated.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(activated.getBody()).containsEntry("status", "SIGNED");
		assertThat(rest.postForEntity(path() + "/documents/" + id + "/manual-signature", auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
	}
	@Test void templateWithTermComputesEndDateWhenContractOmitsIt() {
		var template = rest.postForEntity(path() + "/templates", auth(Map.of("code", "TERM12", "name", "HĐ 12 tháng",
				"body", "HĐ ${employeeName} đến ${effectiveTo}", "termMonths", 12)), Map.class);
		assertThat(template.getStatusCode()).as("%s", template.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(template.getBody()).containsEntry("termMonths", 12);
		LocalDate from = LocalDate.of(2026, 1, 15);
		var document = rest.postForEntity(path() + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", from.toString())), Map.class);
		assertThat(document.getStatusCode()).as("%s", document.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(document.getBody()).containsEntry("effectiveTo", "2027-01-15");
	}
}
