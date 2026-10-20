package vn.crewlink.chat.internal;

import java.util.UUID;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Component;

/**
 * Đẩy sự kiện realtime tới đúng người qua WebSocket. Client SUBSCRIBE:
 * <ul>
 *   <li>/user/queue/chat.messages – tin mới (cả người gửi và người nhận để đồng bộ nhiều tab)</li>
 *   <li>/user/queue/chat.recalled – tin bị thu hồi</li>
 *   <li>/user/queue/chat.read – người kia đã đọc</li>
 *   <li>/user/queue/chat.typing – người kia đang nhập</li>
 *   <li>/user/queue/chat.errors – lỗi khi gửi qua WebSocket</li>
 * </ul>
 * Push khi người nhận không mở trang không nằm ở đây mà ở {@link ChatPushListener}, chạy sau commit.
 */
@Component
class ChatRealtime {

	static final String MESSAGES = "/queue/chat.messages";
	static final String RECALLED = "/queue/chat.recalled";
	static final String READ = "/queue/chat.read";
	static final String TYPING = "/queue/chat.typing";
	static final String ERRORS = "/queue/chat.errors";

	private final SimpMessageSendingOperations messaging;

	ChatRealtime(SimpMessageSendingOperations messaging) {
		this.messaging = messaging;
	}

	void messageCreated(MessageView message) {
		sendToBoth(message, MESSAGES);
	}

	void messageRecalled(MessageView message) {
		sendToBoth(message, RECALLED);
	}

	void read(ReadEvent event) {
		if (event != null) {
			send(event.notifyUserId(), READ, event);
		}
	}

	void typing(TypingEvent event) {
		send(event.notifyUserId(), TYPING, event);
	}

	private void sendToBoth(MessageView message, String destination) {
		send(message.senderId(), destination, message);
		send(message.recipientId(), destination, message);
	}

	private void send(UUID userId, String destination, Object payload) {
		messaging.convertAndSendToUser(userId.toString(), destination, payload);
	}
}
