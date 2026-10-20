package vn.crewlink.chat.internal;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Trạng thái riêng của một người trong hội thoại. Không extend BaseEntity vì không phải aggregate root:
 * dòng thuộc về {@link ChatConversation}, khoá tự nhiên là (conversation_id, user_id).
 */
@Entity
@Table(name = "chat_participants")
class ChatParticipant {

	@EmbeddedId
	private ChatParticipantId id;

	private UUID lastReadMessageId;

	private Instant hiddenAt;

	@Column(name = "is_muted", nullable = false)
	private boolean muted;

	protected ChatParticipant() {
	}

	/** Chỉ dùng trong test; ứng dụng tạo dòng qua {@link ChatParticipantRepository#insertIfAbsent}. */
	ChatParticipant(ChatParticipantId id) {
		this.id = id;
	}

	/** Chỉ coi là ẩn khi ẩn SAU tin cuối: có tin mới đến sau thời điểm ẩn thì hội thoại tự hiện lại. */
	boolean isHiddenFor(Instant lastMessageAt) {
		if (hiddenAt == null) {
			return false;
		}
		return lastMessageAt == null || !lastMessageAt.isAfter(hiddenAt);
	}

	void markRead(UUID messageId) {
		this.lastReadMessageId = messageId;
	}

	void hide(Instant at) {
		this.hiddenAt = at;
	}

	UUID getConversationId() {
		return id.getConversationId();
	}

	UUID getUserId() {
		return id.getUserId();
	}

	UUID getLastReadMessageId() {
		return lastReadMessageId;
	}

	Instant getHiddenAt() {
		return hiddenAt;
	}

	boolean isMuted() {
		return muted;
	}
}
