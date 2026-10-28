package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.support.AbstractIntegrationTest;
import vn.crewlink.employee.EmployeeSettings;

class SettingIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private SettingService settingService;

	@Autowired
	private SettingRegistry registry;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID tenantId;
	private UUID userId;
	private String accessToken;

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@BeforeEach
	void setUp() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "TENANT-" + tenantId, "Công ty Test Settings");
		seedUserAndLogin();
	}

	private void seedUserAndLogin() {
		userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String rawPassword = "SettingPass@" + userId;

		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
		jdbc.update("""
				INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from)
				VALUES (?, ?, ?, 'COMPANY', ?)
				""", UUID.randomUUID(), userId, HR_ROLE_ID, LocalDate.now().minusDays(1));

		Map<String, Object> loginReq = Map.of("phone", phone, "password", rawPassword);
		ResponseEntity<Map> resp = rest.postForEntity("/api/auth/login", loginReq, Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		accessToken = (String) resp.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> authorized(T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(accessToken);
		return new HttpEntity<>(body, headers);
	}

	@Test
	void test3TierFallbackResolution() {
		// 1. Ban đầu chưa set gì -> Fallback về System Default (200m)
		Integer defaultRadius = settingService.get(tenantId, userId, EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M);
		assertThat(defaultRadius).isEqualTo(200);

		// 2. Set Tenant Setting = 350m -> get(tenantId, userId) trả về 350m
		settingService.setTenantSetting(tenantId, EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M, 350);
		Integer tenantRadius = settingService.get(tenantId, userId, EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M);
		assertThat(tenantRadius).isEqualTo(350);

		// 3. Với User Setting: Ban đầu là "system"
		String defaultTheme = settingService.get(tenantId, userId, PlatformSettings.USER_THEME);
		assertThat(defaultTheme).isEqualTo("system");

		// Set User Preference = "dark" -> get(tenantId, userId) trả về "dark"
		settingService.setUserSetting(userId, PlatformSettings.USER_THEME, "dark");
		String userTheme = settingService.get(tenantId, userId, PlatformSettings.USER_THEME);
		assertThat(userTheme).isEqualTo("dark");
	}

	@Test
	void rejectsNegativeOrNonNumericValuesForNumericSettings() {
		for (Object bad : new Object[] {-5, "abc"}) {
			ResponseEntity<Map> response = rest.exchange("/api/settings/tenant", HttpMethod.PUT,
					authorized(Map.of("tenantId", tenantId.toString(), "key", EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M.code(), "value", bad)),
					Map.class);
			assertThat(response.getStatusCode()).as("%s", bad).isEqualTo(HttpStatus.BAD_REQUEST);
		}
		assertThat(settingService.get(tenantId, userId, EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M))
				.isEqualTo(EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M.defaultValue());
	}

	@Test
	void testUserPreferencesRestApi() {
		// 1. Lấy danh sách preferences mặc định của user
		ResponseEntity<List> getResp = rest.exchange(
				"/api/settings/me?tenantId=" + tenantId,
				HttpMethod.GET,
				authorized(null),
				List.class
		);
		assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(getResp.getBody()).extracting(item -> ((Map<?, ?>) item).get("key"))
				.containsExactlyElementsOf(registry.definitions().stream()
						.filter(key -> key.scope() == SettingScope.USER).map(SettingKey::code).toList());

		// 2. Cập nhật preference
		Map<String, Object> updateReq = Map.of(
				"key", "user.theme",
				"value", "dark"
		);
		ResponseEntity<Map> updateResp = rest.exchange(
				"/api/settings/me",
				HttpMethod.PUT,
				authorized(updateReq),
				Map.class
		);
		assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);

		// 3. Xác nhận đã cập nhật
		String theme = settingService.get(tenantId, userId, PlatformSettings.USER_THEME);
		assertThat(theme).isEqualTo("dark");
	}

	@Test
	void testTenantSettingsRestApi() {
		// 1. Lấy danh sách settings của Tenant
		ResponseEntity<List> getResp = rest.exchange(
				"/api/settings/tenant?tenantId=" + tenantId,
				HttpMethod.GET,
				authorized(null),
				List.class
		);
		assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(getResp.getBody()).extracting(item -> ((Map<?, ?>) item).get("key"))
				.containsExactlyElementsOf(registry.definitions().stream()
						.filter(key -> key.scope() == SettingScope.TENANT).map(SettingKey::code).toList());

		// 2. Cập nhật setting cho Tenant
		Map<String, Object> updateReq = Map.of(
				"tenantId", tenantId.toString(),
				"key", "attendance.default_radius_m",
				"value", 500
		);
		ResponseEntity<Map> updateResp = rest.exchange(
				"/api/settings/tenant",
				HttpMethod.PUT,
				authorized(updateReq),
				Map.class
		);
		assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);

		// 3. Xác nhận đã cập nhật
		Integer radius = settingService.getTenantSetting(tenantId, EmployeeSettings.ATTENDANCE_DEFAULT_RADIUS_M);
		assertThat(radius).isEqualTo(500);
	}
}
