package vn.crewlink.chat.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "chat_messages")
class ChatMessage extends BaseEntity {

	/** Cột content là NOT NULL nên tin đã thu hồi lưu chuỗi rỗng thay vì null. */
	static final String RECALLED_CONTENT = "";

	@Column(nullable = false, updatable = false)
	private UUID conversationId;

	@Column(nullable = false, updatable = false)
	private UUID senderId;

	@Column(nullable = false, columnDefinition = "text")
	private String content;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private MessageType type;

	private Instant recalledAt;

	/** Tệp đính kèm của tin IMAGE/FILE (stored_files, PRIVATE_SIGNED); null với TEXT. */
	@Column(updatable = false)
	private UUID fileId;

	/** Tên gốc để hiển thị — storage chỉ giữ tên đã làm sạch về ASCII. */
	@Column(updatable = false)
	private String fileName;

	@Column(updatable = false)
	private String fileContentType;

	@Column(updatable = false)
	private Long fileSize;

	protected ChatMessage() {
	}

	ChatMessage(UUID conversationId, UUID senderId, String content, MessageType type) {
		this.conversationId = conversationId;
		this.senderId = senderId;
		this.content = content;
		this.type = type;
	}

	ChatMessage(UUID conversationId, UUID senderId, String caption, MessageType type,
			UUID fileId, String fileName, String fileContentType, long fileSize) {
		this(conversationId, senderId, caption, type);
		this.fileId = fileId;
		this.fileName = fileName;
		this.fileContentType = fileContentType;
		this.fileSize = fileSize;
	}

	public boolean isRecalled() {
		return recalledAt != null;
	}

	/** Xoá nội dung ngay khi thu hồi để tin không còn đọc được kể cả khi query thẳng DB. */
	void recall(Instant at) {
		this.recalledAt = at;
		this.content = RECALLED_CONTENT;
	}

	public UUID getConversationId() {
		return conversationId;
	}

	public UUID getSenderId() {
		return senderId;
	}

	public String getContent() {
		return content;
	}

	public MessageType getType() {
		return type;
	}

	public Instant getRecalledAt() {
		return recalledAt;
	}

	public UUID getFileId() {
		return fileId;
	}

	public String getFileName() {
		return fileName;
	}

	public String getFileContentType() {
		return fileContentType;
	}

	public Long getFileSize() {
		return fileSize;
	}
}
