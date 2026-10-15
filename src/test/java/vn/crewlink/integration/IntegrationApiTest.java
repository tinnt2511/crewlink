package vn.crewlink.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;
import vn.crewlink.support.AbstractIntegrationTest;

@TestPropertySource(properties = {
		"crewlink.integration.webhook-allowed-hosts=hooks.example.test",
		"crewlink.integration.webhook-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"crewlink.integration.webhook-dispatch-ms=3600000"})
class IntegrationApiTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ApplicationContext context;
	private UUID tenant, employee, site;
	private String token;
	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); site = UUID.randomUUID();
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "INT-" + tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'SITE')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Kỹ sư', 5)", position, unit, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, status) VALUES (?, ?, 'Công trình', 'ACTIVE')", site, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')",
				employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) "
				+ "VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, site, LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"INTEGRATION_MANAGE", "INTEGRATION_INGEST", "INTEGRATION_EXPORT"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'integration') ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		UUID user = UUID.randomUUID(); String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers); }
	private String base() { return "/api/integrations/tenants/" + tenant; }
	@Test void authenticatedIdempotentIngestAndWebhookOutbox() {
		var registration = rest.postForEntity(base() + "/webhooks", auth(Map.of("eventType", "attendance.punch.accepted",
				"targetUrl", "https://hooks.example.test/events")), Map.class);
		assertThat(registration.getStatusCode()).as("%s", registration.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(registration.getBody().get("secret")).isNotNull();
		assertThat(rest.postForEntity(base() + "/webhooks", auth(Map.of("eventType", "attendance.punch.accepted",
				"targetUrl", "http://localhost/events")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		String event = UUID.randomUUID().toString();
		// Postgres timestamptz giữ microsecond; nanos của Instant.now() trên Windows làm replay lệch equals.
		var body = Map.of("employeeId", employee, "workSiteId", site, "source", "DEVICE", "direction", "IN",
				"externalEventId", event, "occurredAt", Instant.now().truncatedTo(ChronoUnit.MICROS).toString());
		var response = rest.postForEntity(base() + "/attendance/events", auth(body), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.postForEntity(base() + "/attendance/events", auth(body), Map.class).getBody().get("id"))
				.isEqualTo(response.getBody().get("id"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject("SELECT count(*) FROM webhook_deliveries WHERE event_id = ?", Integer.class,
					UUID.fromString((String) response.getBody().get("id")))).isEqualTo(1));
		ReflectionTestUtils.invokeMethod(context.getBean("webhookService"), "dispatchOne");
		assertThat(jdbc.queryForObject("SELECT attempts FROM webhook_deliveries WHERE event_id = ?", Integer.class,
				UUID.fromString((String) response.getBody().get("id")))).isEqualTo(1);
		assertThat(rest.postForEntity(base() + "/attendance/events", body, Map.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);
		UUID outsider = UUID.randomUUID(); String outsiderPhone = "09" + Math.abs(outsider.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				outsider, outsiderPhone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), outsider,
				UUID.fromString("00000000-0000-0000-0001-000000000004"), tenant, LocalDate.now().minusDays(1));
		var outsiderLogin = rest.postForEntity("/api/auth/login", Map.of("phone", outsiderPhone, "password", "Pass@123"), Map.class);
		HttpHeaders outsiderHeaders = new HttpHeaders(); outsiderHeaders.setBearerAuth((String) outsiderLogin.getBody().get("accessToken"));
		assertThat(rest.postForEntity(base() + "/attendance/events", new HttpEntity<>(body, outsiderHeaders), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var export = rest.exchange(base() + "/attendance/export?from=" + LocalDate.now().minusDays(1)
				+ "&to=" + LocalDate.now(), HttpMethod.GET, auth(null), byte[].class);
		assertThat(export.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(export.getBody()).isNotEmpty();
	}
	@Test void importsExcelAndRejectsFormulaCells() throws Exception {
		byte[] data;
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("attendance");
			var head = sheet.createRow(0);
			String[] names = {"employeeId", "workSiteId", "source", "direction", "externalEventId", "occurredAt"};
			for (int i = 0; i < names.length; i++) head.createCell(i).setCellValue(names[i]);
			var row = sheet.createRow(1);
			String[] values = {employee.toString(), site.toString(), "DEVICE", "IN", UUID.randomUUID().toString(), Instant.now().toString()};
			for (int i = 0; i < values.length; i++) row.createCell(i).setCellValue(values[i]);
			workbook.write(output); data = output.toByteArray();
		}
		var parts = new LinkedMultiValueMap<String, Object>();
		parts.add("file", new org.springframework.core.io.ByteArrayResource(data) {
			@Override public String getFilename() { return "events.xlsx"; }
		});
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		var imported = rest.postForEntity(base() + "/attendance/import", new HttpEntity<>(parts, headers), java.util.List.class);
		assertThat(imported.getStatusCode()).as("%s", imported.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(imported.getBody()).hasSize(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_punches WHERE tenant_id = ?", Integer.class, tenant)).isEqualTo(1);
		byte[] formulaData;
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("attendance");
			var head = sheet.createRow(0);
			String[] names = {"employeeId", "workSiteId", "source", "direction", "externalEventId", "occurredAt"};
			for (int i = 0; i < names.length; i++) head.createCell(i).setCellValue(names[i]);
			var row = sheet.createRow(1);
			row.createCell(0).setCellFormula("1+1");
			workbook.write(output); formulaData = output.toByteArray();
		}
		var badParts = new LinkedMultiValueMap<String, Object>();
		badParts.add("file", new org.springframework.core.io.ByteArrayResource(formulaData) {
			@Override public String getFilename() { return "formula.xlsx"; }
		});
		assertThat(rest.postForEntity(base() + "/attendance/import", new HttpEntity<>(badParts, headers), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_punches WHERE tenant_id = ?", Integer.class, tenant)).isEqualTo(1);
	}
}
