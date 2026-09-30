package vn.crewlink.platform;

/**
 * DTO trả về thông tin giá trị cấu hình kèm nguồn gốc phân giải (USER / TENANT / SYSTEM).
 */
public record SettingResponse(
		String key,
		Object value,
		SettingType type,
		SettingScope resolvedFrom,
		String description
) {}
