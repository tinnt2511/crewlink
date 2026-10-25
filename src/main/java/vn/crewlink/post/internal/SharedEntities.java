package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Tag dùng chung cho post và blog; slug là khoá so khớp nên "An toàn" và "an toan" là một tag. */
@Entity
@Table(name = "tags")
class Tag extends BaseEntity {
	static final int MAX_NAME_LENGTH = 50;
	static final int MAX_SLUG_LENGTH = 60;
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Column(nullable = false, updatable = false) private String name;
	@Column(nullable = false, updatable = false) private String slug;
	protected Tag() {}
	Tag(UUID tenantId, String name, String slug) { this.tenantId = tenantId; this.name = name; this.slug = slug; }
	public UUID getTenantId() { return tenantId; }
	public String getName() { return name; }
	public String getSlug() { return slug; }
}

/** ADR-006: tham chiếu đa hình (targetType, targetId), không FK tới posts/blogs; service kiểm đích tồn tại. */
@Entity
@Table(name = "content_comments")
class ContentComment extends BaseEntity {
	static final int MAX_CONTENT_LENGTH = 2000;
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private TargetType targetType;
	@Column(nullable = false, updatable = false) private UUID targetId;
	@Column(nullable = false, updatable = false) private UUID authorUserId;
	@Column(nullable = false) private String content;
	private Instant editedAt;
	private Instant deletedAt;
	private UUID deletedBy;
	protected ContentComment() {}
	ContentComment(UUID tenantId, TargetType targetType, UUID targetId, UUID authorUserId, String content) {
		this.tenantId = tenantId; this.targetType = targetType; this.targetId = targetId;
		this.authorUserId = authorUserId; this.content = content;
	}
	void edit(String content, Instant now) { this.content = content; this.editedAt = now; }
	void delete(UUID by, Instant now) { deletedAt = now; deletedBy = by; }
	boolean isAuthor(UUID userId) { return authorUserId.equals(userId); }
	public TargetType getTargetType() { return targetType; }
	public UUID getTargetId() { return targetId; }
	public UUID getAuthorUserId() { return authorUserId; }
	public String getContent() { return content; }
	public Instant getEditedAt() { return editedAt; }
}

@Entity
@Table(name = "content_reactions")
class ContentReaction extends BaseEntity {
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private TargetType targetType;
	@Column(nullable = false, updatable = false) private UUID targetId;
	@Column(nullable = false, updatable = false) private UUID userId;
	@Enumerated(EnumType.STRING) @Column(nullable = false) private ReactionType reactionType;
	protected ContentReaction() {}
	ContentReaction(UUID tenantId, TargetType targetType, UUID targetId, UUID userId, ReactionType reactionType) {
		this.tenantId = tenantId; this.targetType = targetType; this.targetId = targetId; this.userId = userId;
		this.reactionType = reactionType;
	}
	void change(ReactionType reactionType) { this.reactionType = reactionType; }
	public UUID getTargetId() { return targetId; }
	public UUID getUserId() { return userId; }
	public ReactionType getReactionType() { return reactionType; }
}
