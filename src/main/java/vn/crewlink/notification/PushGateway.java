package vn.crewlink.notification;

/**
 * Điểm cắm nhà cung cấp push (FCM/APNs). Repo chưa kèm bản triển khai: khai báo một bean implement interface này
 * thì kênh PUSH tự bật. Ném exception khi gửi lỗi để hệ thống thử lại có giới hạn.
 */
public interface PushGateway {
	void send(String platform, String deviceToken, String title, String body, String link) throws Exception;
}
