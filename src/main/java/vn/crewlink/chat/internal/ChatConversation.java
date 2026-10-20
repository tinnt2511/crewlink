package vn.crewlink.chat.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import vn.crewlink.platform.BaseEntity;

/**
 * Hội thoại 1-1, luôn có userAId &lt; userBId (xem {@link UserPair}). Dòng mới được tạo bằng native
 * INSERT ... ON CONFLICT trong repository chứ không qua persist, để hai người cùng bấm "Nhắn tin"
 * một lúc không sinh hai hội thoại.
 */
@Entity
@Table(name = "chat_conversations")
class ChatConversation extends BaseEntity {

	@Column(name = "user_a_id", nullable = false, updatable = false)
	private UUID userAId;

	@Column(name = "user_b_id", nullable = false, updatable = false)
	private UUID userBId;

	private UUID lastMessageId;

	private Instant lastMessageAt;

	protected ChatConversation() {
	}

	/** Chỉ dùng trong test; ứng dụng tạo hội thoại qua {@link ChatConversationRepository#insertIfAbsent}. */
	ChatConversation(UserPair pair) {
		this.userAId = pair.userA();
		this.userBId = pair.userB();
	}

	boolean hasParticipant(UUID userId) {
		return userAId.equals(userId) || userBId.equals(userId);
	}

	UUID otherUser(UUID me) {
		if (userAId.equals(me)) {
			return userBId;
		}
		if (userBId.equals(me)) {
			return userAId;
		}
		throw new IllegalArgumentException("Người dùng " + me + " không thuộc hội thoại " + getId());
	}

	/** Giữ tin cuối trên hội thoại để sắp danh sách mà không phải quét chat_messages. */
	void onNewMessage(ChatMessage message) {
		this.lastMessageId = message.getId();
		this.lastMessageAt = message.getCreatedAt();
	}

	UUID getUserAId() {
		return userAId;
	}

	UUID getUserBId() {
		return userBId;
	}

	UUID getLastMessageId() {
		return lastMessageId;
	}

	Instant getLastMessageAt() {
		return lastMessageAt;
	}
}
