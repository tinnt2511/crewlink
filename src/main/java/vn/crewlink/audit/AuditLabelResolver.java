package vn.crewlink.audit;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Module nghiệp vụ đăng ký bean này để nhật ký hiển thị tên dễ nhận biết thay vì UUID.
 * Audit không biết bảng của module khác; chỉ gọi resolver theo {@link #aggregateType()}.
 */
public interface AuditLabelResolver {
	/** Loại hồ sơ mà resolver xử lý, một giá trị của {@link AuditEntityTypes}. */
	String aggregateType();

	/** Nhãn cho từng hồ sơ; hồ sơ không còn tồn tại thì không có trong kết quả. */
	Map<UUID, String> labels(UUID tenantId, Collection<UUID> ids);
}
