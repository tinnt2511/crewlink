package vn.crewlink.organization;

import java.util.UUID;

/** Phát ra khi công ty (tenant) mới được tạo, để các module seed dữ liệu mặc định. */
public record TenantCreated(UUID tenantId) {
}
