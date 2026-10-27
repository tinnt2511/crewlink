package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "posts")
class Post extends BaseEntity {
	static final int MAX_CONTENT_LENGTH = 5000;
	static final int MAX_HIDDEN_REASON_LENGTH = 500;
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Column(nullable = false, updatable = false) private UUID authorUserId;
	private UUID groupId;
	@Column(nullable = false, columnDefinition = "text") private String content;
	@Enumerated(EnumType.STRING) @Column(nullable = false) private Visibility visibility;
	@Enumerated(EnumType.STRING) @Column(nullable = false) private PostStatus status;
	private Instant editedAt;
	private Instant pinnedAt;
	private UUID pinnedBy;
	private Instant hiddenAt;
	private UUID hiddenBy;
	private String hiddenReason;
	/** Counter phi chuẩn hoá (ADR-006) chỉ tăng/giảm bằng UPDATE nguyên tử, entity không bao giờ ghi đè. */
	@Column(insertable = false, updatable = false) private int commentCount;
	@Column(insertable = false, updatable = false) private int reactionCount;
	private Instant deletedAt;
	private UUID deletedBy;
	protected Post() {}
	Post(UUID tenantId, UUID authorUserId, String content, Visibility visibility, UUID groupId) {
		this.tenantId = tenantId; this.authorUserId = authorUserId; this.content = content;
		this.visibility = visibility; this.groupId = groupId; this.status = PostStatus.PUBLISHED;
	}
	/** is_edited của ERD suy ra từ editedAt != null, không lưu thêm cột cờ. */
	void edit(String content, Visibility visibility, UUID groupId, Instant now) {
		this.content = content; this.visibility = visibility; this.groupId = groupId; this.editedAt = now;
	}
	/** Ghim lại bài đã ghim giữ nguyên thời điểm cũ để thứ tự bài ghim không đổi khi bấm lặp. */
	void pin(UUID by, Instant now) {
		if (pinnedAt != null) return;
		pinnedAt = now; pinnedBy = by;
	}
	void unpin() { pinnedAt = null; pinnedBy = null; }
	/** Bài bị ẩn không còn ghim, kẻo bài ghim chiếm chỗ mà không ai thấy. */
	void hide(UUID by, String reason, Instant now) {
		status = PostStatus.HIDDEN; hiddenAt = now; hiddenBy = by; hiddenReason = reason; unpin();
	}
	void unhide() { status = PostStatus.PUBLISHED; hiddenAt = null; hiddenBy = null; hiddenReason = null; }
	void delete(UUID by, Instant now) { deletedAt = now; deletedBy = by; unpin(); }
	boolean isAuthor(UUID userId) { return authorUserId.equals(userId); }
	boolean isPublished() { return status == PostStatus.PUBLISHED; }
	public UUID getTenantId() { return tenantId; }
	public UUID getAuthorUserId() { return authorUserId; }
	public UUID getGroupId() { return groupId; }
	public String getContent() { return content; }
	public Visibility getVisibility() { return visibility; }
	public PostStatus getStatus() { return status; }
	public Instant getEditedAt() { return editedAt; }
	public Instant getPinnedAt() { return pinnedAt; }
	public Instant getHiddenAt() { return hiddenAt; }
	public String getHiddenReason() { return hiddenReason; }
	public int getCommentCount() { return commentCount; }
	public int getReactionCount() { return reactionCount; }
	public Instant getDeletedAt() { return deletedAt; }
}

@Entity
@Table(name = "post_media")
class PostMedia extends BaseEntity {
	static final int MAX_PER_POST = 10;
	@Column(nullable = false, updatable = false) private UUID postId;
	@Column(nullable = false, updatable = false) private UUID fileId;
	@Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private MediaKind kind;
	@Column(nullable = false) private int sortOrder;
	/** Tên gốc để hiển thị — storage chỉ giữ tên đã làm sạch về ASCII. */
	@Column(nullable = false, updatable = false) private String fileName;
	@Column(nullable = false, updatable = false) private String contentType;
	@Column(nullable = false, updatable = false) private long sizeBytes;
	protected PostMedia() {}
	PostMedia(UUID postId, UUID fileId, MediaKind kind, int sortOrder, String fileName, String contentType, long sizeBytes) {
		this.postId = postId; this.fileId = fileId; this.kind = kind; this.sortOrder = sortOrder;
		this.fileName = fileName; this.contentType = contentType; this.sizeBytes = sizeBytes;
	}
	public UUID getPostId() { return postId; }
	UUID getFileId() { return fileId; }
	public MediaKind getKind() { return kind; }
	public int getSortOrder() { return sortOrder; }
	public String getFileName() { return fileName; }
	public String getContentType() { return contentType; }
	public long getSizeBytes() { return sizeBytes; }
}

@Entity
@Table(name = "post_mentions")
class PostMention extends BaseEntity {
	@Column(nullable = false, updatable = false) private UUID postId;
	@Column(nullable = false, updatable = false) private UUID mentionedUserId;
	protected PostMention() {}
	PostMention(UUID postId, UUID mentionedUserId) { this.postId = postId; this.mentionedUserId = mentionedUserId; }
	public UUID getPostId() { return postId; }
	public UUID getMentionedUserId() { return mentionedUserId; }
}

@Entity
@Table(name = "post_tags")
class PostTag extends BaseEntity {
	@Column(nullable = false, updatable = false) private UUID postId;
	@Column(nullable = false, updatable = false) private UUID tagId;
	protected PostTag() {}
	PostTag(UUID postId, UUID tagId) { this.postId = postId; this.tagId = tagId; }
	public UUID getPostId() { return postId; }
	public UUID getTagId() { return tagId; }
}
