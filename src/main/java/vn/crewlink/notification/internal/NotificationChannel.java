package vn.crewlink.notification.internal;

import java.util.UUID;

/** Một kênh chuyển tiếp ra ngoài; {@link #available()} false khi chưa cấu hình nên không tạo bản giao nào. */
interface NotificationChannel {
	record Outbound(UUID notificationId, UUID userId, String title, String body, String link, String email, String phone) {}
	String code();
	boolean available();
	/** @return false nếu người nhận thiếu thông tin liên hệ cho kênh này (không tính là lỗi, không tạo bản giao). */
	boolean canReach(Outbound message);
	void send(Outbound message) throws Exception;
}
