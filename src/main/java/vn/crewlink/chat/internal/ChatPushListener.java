package vn.crewlink.chat.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.chat.ChatMessageSent;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

/**
 * Báo người nhận có tin mới qua module notification (template CHAT_MESSAGE, kênh PUSH). Chạy sau commit
 * và bất đồng bộ nên push chậm/lỗi không làm chậm hay rollback việc gửi tin.
 */
@Component
class ChatPushListener {

	static final String TEMPLATE = "CHAT_MESSAGE";
	static final int MAX_PREVIEW_LENGTH = 120;

	private static final Logger log = LoggerFactory.getLogger(ChatPushListener.class);

	private final ChatMessageRepository messages;
	private final ChatParticipantRepository participants;
	private final UserDirectory users;
	private final NotificationService notifications;

	ChatPushListener(ChatMessageRepository messages, ChatParticipantRepository participants,
			UserDirectory users, NotificationService notifications) {
		this.messages = messages;
		this.participants = participants;
		this.users = users;
		this.notifications = notifications;
	}

	@ApplicationModuleListener
	void on(ChatMessageSent event) {
		try {
			boolean muted = participants.findById(new ChatParticipantId(event.conversationId(), event.recipientId()))
					.map(ChatParticipant::isMuted).orElse(false);
			if (muted) {
				return;
			}
			// Tin có thể đã bị thu hồi trong lúc event chờ xử lý — khi đó không được lộ nội dung qua push.
			ChatMessage message = messages.findById(event.messageId()).filter(m -> !m.isRecalled()).orElse(null);
			if (message == null) {
				return;
			}
			Map<UUID, UserDirectory.Profile> profiles = users.profiles(List.of(event.senderId(), event.recipientId()));
			UserDirectory.Profile recipient = profiles.get(event.recipientId());
			// notification bắt buộc tenant (preference/template theo tenant); tài khoản chưa gắn nhân viên thì bỏ push.
			if (recipient == null || recipient.tenantId() == null) {
				return;
			}
			UserDirectory.Profile sender = profiles.get(event.senderId());
			String senderName = sender != null && sender.fullName() != null ? sender.fullName() : "Tin nhắn mới";
			notifications.notify(new NotificationCommand(
					recipient.tenantId(),
					event.recipientId(),
					TEMPLATE,
					Map.of("senderName", senderName, "preview", preview(previewText(message))),
					Map.of("path", "/chat/" + event.conversationId()),
					null,
					"chat:message:" + event.messageId(),
					null));
		} catch (RuntimeException e) {
			// Không ném lại: tin đã gửi thành công, để Modulith retry push lỗi chỉ gây spam log, không có ích.
			log.warn("Không gửi được thông báo cho tin chat {}", event.messageId(), e);
		}
	}

	/** Ảnh/tệp không kèm chú thích thì nội dung rỗng; báo loại tệp để thông báo không trống trơn. */
	static String previewText(ChatMessage message) {
		String content = message.getContent();
		if (message.getFileId() == null || (content != null && !content.isBlank())) {
			return content;
		}
		return message.getType() == MessageType.IMAGE ? "📷 Đã gửi một ảnh" : "📎 " + message.getFileName();
	}

	static String preview(String content) {
		if (content == null) {
			return "";
		}
		String oneLine = content.strip().replaceAll("\\s+", " ");
		return oneLine.length() <= MAX_PREVIEW_LENGTH ? oneLine : oneLine.substring(0, MAX_PREVIEW_LENGTH - 1) + "…";
	}
}
