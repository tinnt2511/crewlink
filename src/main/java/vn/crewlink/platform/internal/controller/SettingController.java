package vn.crewlink.platform.internal.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingRegistry;
import vn.crewlink.platform.SettingResponse;
import vn.crewlink.platform.SettingService;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_READ;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_READ;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_WRITE;

@RestController
@RequestMapping("/api/settings")
@Tag(name = "Settings", description = "Quản lý cấu hình đa cấp (User Preferences & Tenant Settings)")
public class SettingController {

	private final SettingService settingService;
	private final SettingRegistry registry;

	public SettingController(SettingService settingService, SettingRegistry registry) {
		this.settingService = settingService;
		this.registry = registry;
	}

	@GetMapping("/me")
	@Operation(summary = "Lấy danh sách tùy chọn cá nhân của người dùng hiện tại")
	public List<SettingResponse> getMyPreferences(
			@RequestParam(value = "tenantId", required = false) UUID tenantId,
			@AuthenticationPrincipal Jwt jwt
	) {
		UUID userId = UUID.fromString(jwt.getSubject());
		return settingService.getUserPreferences(tenantId, userId);
	}

	@PutMapping("/me")
	@ResponseStatus(HttpStatus.OK)
	@Operation(summary = "Cập nhật tùy chọn cá nhân của người dùng")
	public Map<String, String> updateMyPreference(
			@RequestBody Map<String, Object> request,
			@AuthenticationPrincipal Jwt jwt
	) {
		UUID userId = UUID.fromString(jwt.getSubject());
		String key = (String) request.get("key");
		Object value = request.get("value");

		if (key == null || value == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing key or value");
		}

		SettingKey<?> settingKey = registry.findByCode(key);
		if (settingKey == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown setting key: " + key);
		}

		settingService.setUserSetting(userId, (SettingKey<Object>) settingKey, value);
		return Map.of("status", "SUCCESS", "message", "User preference updated");
	}

	@GetMapping("/tenant")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "') or hasAuthority('" + EMPLOYEE_READ + "')")
	@Operation(summary = "Lấy danh sách cấu hình của công ty / doanh nghiệp")
	public List<SettingResponse> getTenantSettings(@RequestParam("tenantId") UUID tenantId) {
		return settingService.getTenantSettings(tenantId);
	}

	@PutMapping("/tenant")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_WRITE + "') or hasAuthority('" + EMPLOYEE_ASSIGNMENT_WRITE + "')")
	@ResponseStatus(HttpStatus.OK)
	@Operation(summary = "Cập nhật cấu hình công ty (Yêu cầu quyền Admin / HR)")
	public Map<String, String> updateTenantSetting(@RequestBody Map<String, Object> request) {
		String tenantIdStr = (String) request.get("tenantId");
		String key = (String) request.get("key");
		Object value = request.get("value");

		if (tenantIdStr == null || key == null || value == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing tenantId, key, or value");
		}

		UUID tenantId = UUID.fromString(tenantIdStr);
		SettingKey<?> settingKey = registry.findByCode(key);
		if (settingKey == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown setting key: " + key);
		}

		settingService.setTenantSetting(tenantId, (SettingKey<Object>) settingKey, value);
		return Map.of("status", "SUCCESS", "message", "Tenant setting updated");
	}
}
