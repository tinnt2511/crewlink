package vn.crewlink.platform;

import java.util.List;
import java.util.UUID;

/**
 * Public Service cho việc đọc và ghi cấu hình đa cấp (User -> Tenant -> System Defaults).
 */
public interface SettingService {

	/**
	 * Lấy giá trị setting có fallback tự động: User -> Tenant -> System Default.
	 */
	<T> T get(UUID tenantId, UUID userId, SettingKey<T> key);

	/**
	 * Lấy giá trị setting cấp Tenant (bỏ qua User Preference).
	 */
	<T> T getTenantSetting(UUID tenantId, SettingKey<T> key);

	/**
	 * Lưu hoặc cập nhật cấu hình cho Tenant.
	 */
	<T> void setTenantSetting(UUID tenantId, SettingKey<T> key, T value);

	/**
	 * Lưu hoặc cập nhật tùy chọn cho User.
	 */
	<T> void setUserSetting(UUID userId, SettingKey<T> key, T value);

	/**
	 * Lấy danh sách tất cả tùy chọn cá nhân của User (kèm fallback nếu chưa set).
	 */
	List<SettingResponse> getUserPreferences(UUID tenantId, UUID userId);

	/**
	 * Lấy danh sách tất cả cấu hình của Tenant.
	 */
	List<SettingResponse> getTenantSettings(UUID tenantId);
}
