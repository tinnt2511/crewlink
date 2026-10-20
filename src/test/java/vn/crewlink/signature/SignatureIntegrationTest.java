package vn.crewlink.signature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.crewlink.support.AbstractIntegrationTest;

@Import(SignatureIntegrationTest.FakeCaConfig.class)
class SignatureIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@DynamicPropertySource static void signatureProperty(DynamicPropertyRegistry registry) {
		registry.add("crewlink.signature.provider", () -> "FAKE_CA");
	}
	@TestConfiguration static class FakeCaConfig {
		@Bean SignatureAdapter fakeSignatureAdapter() {
			return new SignatureAdapter() {
				@Override public String providerCode() { return "FAKE_CA"; }
				@Override public String start(UUID tenantId, byte[] document, UUID signerUserId) {
					assertThat(document.length).isGreaterThan(100); return UUID.randomUUID().toString();
				}
				@Override public Optional<SignedPdf> pollVerified(String providerReference) {
					return Optional.of(new SignedPdf("%PDF-1.4 fake adapter test only".getBytes()));
				}
			};
		}
	}
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant;
	private UUID employee;
	private UUID signer;
	private String token;
	private UUID employeeUser;
	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); signer = UUID.randomUUID(); employeeUser = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "SIG-" + tenant, "Công ty");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')",
				employee, tenant, LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"CONTRACT_READ", "CONTRACT_WRITE", "SIGNATURE_READ", "SIGNATURE_REQUEST"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("CONTRACT") ? "contract" : "signature");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		String phone = "09" + Math.abs(signer.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				signer, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), signer, HR, tenant, LocalDate.now().minusDays(1));
		String empPhone = "08" + Math.abs(employeeUser.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				employeeUser, empPhone, passwords.encode("Pass@123"), employee);
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	@Test void verifiedProviderResultMarksContractSignedAndProjectsEvent() {
		String base = "/api/contracts/tenants/" + tenant;
		var template = rest.postForEntity(base + "/templates", auth(Map.of("code", "TEST", "name", "Mẫu",
				"body", "Hợp đồng với ${employeeName}")), Map.class);
		assertThat(template.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var contract = rest.postForEntity(base + "/documents", auth(Map.of("employeeId", employee,
				"templateId", template.getBody().get("id"), "effectiveFrom", "2026-10-02",
				"effectiveTo", "2027-10-01")), Map.class);
		assertThat(contract.getStatusCode()).as("%s", contract.getBody()).isEqualTo(HttpStatus.CREATED);
		String id = (String) contract.getBody().get("id");
		var started = rest.postForEntity(base + "/documents/" + id + "/signature-requests",
				auth(Map.of("signerUserId", signer)), Map.class);
		assertThat(started.getStatusCode()).as("%s", started.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(started.getBody().get("status")).isEqualTo("PENDING_SIGNATURE");
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, signer, "SIGNATURE_REQUESTED")).isEqualTo(1));
		String requestId = (String) started.getBody().get("signatureRequestId");
		String signPath = "/api/signatures/tenants/" + tenant + "/requests/" + requestId;
		var finished = rest.postForEntity(signPath + "/poll", auth(null), Map.class);
		assertThat(finished.getStatusCode()).as("%s", finished.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(finished.getBody().get("status")).isEqualTo("COMPLETED");
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			var updated = rest.exchange(base + "/documents/" + id, HttpMethod.GET, auth(null), Map.class);
			assertThat(updated.getBody().get("status")).isEqualTo("SIGNED");
			assertThat(updated.getBody().get("signedFileId")).isEqualTo(finished.getBody().get("signedFileId"));
		});
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, employeeUser, "CONTRACT_SIGNED")).isEqualTo(1));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE aggregate_type = 'CONTRACT' AND aggregate_id = ? AND action = 'SIGNED'",
				Integer.class, UUID.fromString(id))).isEqualTo(1);
		assertThat(rest.postForEntity(signPath + "/poll", auth(null), Map.class).getBody().get("status"))
				.isEqualTo("COMPLETED");
		assertThat(rest.postForEntity(signPath + "/poll", null, Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
