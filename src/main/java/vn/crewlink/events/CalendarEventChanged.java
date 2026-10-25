package vn.crewlink.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Phát khi một sự kiện đổi trạng thái hoặc danh sách người tham dự thay đổi (tạo, sửa, huỷ, trả lời, điểm danh,
 * rời nhóm). Chỉ mang khoá: consumer (read model đồ thị) đọc lại trạng thái hiện hành qua {@link EventGraphQuery},
 * nên bản tin đến muộn hay lặp lại đều không làm sai dữ liệu.
 */
public record CalendarEventChanged(UUID tenantId, UUID eventId, Instant occurredAt) {}
