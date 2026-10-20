package vn.crewlink.chat.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record OpenConversationRequest(UUID otherUserId) {}

/**
 * Truyền conversationId (đã có hội thoại) HOẶC recipientId (nhắn lần đầu, server tự tạo hội thoại).
 * clientMsgId là mã tạm client tự sinh; server trả lại để client khớp với tin đang hiện "đang gửi".
 */
record SendMessageRequest(UUID conversationId, UUID recipientId, String content, MessageType type, String clientMsgId) {}

record ReadRequest(UUID conversationId, UUID messageId) {}

record RecallRequest(UUID messageId) {}

record TypingRequest(UUID conversationId, boolean typing) {}

record ChatUserView(UUID id, String fullName, String avatarUrl) {
	static final String UNKNOWN_NAME = "Người dùng không tồn tại";

	static ChatUserView unknown(UUID id) {
		return new ChatUserView(id, UNKNOWN_NAME, null);
	}
}

/** Tin đã thu hồi trả content = null, attachment = null, recalled = true. */
record MessageView(UUID id, UUID conversationId, UUID senderId, UUID recipientId, String content,
		MessageType type, boolean recalled, Instant createdAt, String clientMsgId, AttachmentView attachment) {}

/** Thông tin tệp kèm tin IMAGE/FILE; đường dẫn xem lấy riêng qua GET /messages/{id}/attachment vì có hạn. */
record AttachmentView(String fileName, String contentType, long sizeBytes) {}

/** URL có chữ ký HMAC, sống ngắn: client lấy lại khi hết hạn thay vì lưu lâu. */
record AttachmentLink(String url, Instant expiresAt, String fileName, String contentType, long sizeBytes) {}

record ConversationView(UUID id, ChatUserView otherUser, MessageView lastMessage, Instant lastMessageAt,
		long unreadCount, UUID otherLastReadMessageId) {}

/** items xếp CŨ → MỚI để client hiển thị luôn; nextBefore truyền vào ?before= để tải trang cũ hơn, null là hết. */
record MessagePage(List<MessageView> items, UUID nextBefore) {}

/** Báo cho notifyUserId: readerId đã đọc tới lastReadMessageId. */
record ReadEvent(UUID conversationId, UUID readerId, UUID lastReadMessageId, UUID notifyUserId) {}

/** Báo cho notifyUserId: userId đang nhập (typing = true) hoặc đã dừng. */
record TypingEvent(UUID conversationId, UUID userId, boolean typing, UUID notifyUserId) {}

/** Một người trong danh bạ chat. id là users.id — dùng thẳng làm otherUserId khi mở hội thoại. */
record ChatContactView(UUID id, String fullName, String avatarUrl, String orgUnitName, String positionTitle) {}

/** Cùng dạng phân trang với inbox thông báo: hasMore nhờ lấy dư một dòng thay vì COUNT(*). */
record ContactPage(List<ChatContactView> items, int page, int size, boolean hasMore) {}

/** Lỗi trả về qua WebSocket (/user/queue/chat.errors) vì STOMP không có HTTP status. */
record ChatErrorView(String code, String message) {}
