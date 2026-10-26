package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import vn.crewlink.platform.BaseEntity;

/**
 * Vòng đời ADR-004: DRAFT → PENDING_REVIEW → PUBLISHED → ARCHIVED, nhánh REJECTED quay lại DRAFT khi tác giả sửa.
 * Entity chỉ giữ chuyển trạng thái; ai được chuyển do BlogService kiểm.
 */
@Entity
@Table(name = "blogs")
class Blog extends BaseEntity {
	static final int MAX_TITLE_LENGTH = 255;
	static final int MAX_SUMMARY_LENGTH = 500;
	static final int MAX_SLUG_LENGTH = 300;
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Column(nullable = false, updatable = false) private UUID authorUserId;
	private UUID categoryId;
	@Column(nullable = false) private String title;
	@Column(nullable = false) private String slug;
	private String summary;
	/** Chuỗi JSON ghi thẳng vào jsonb; ép kiểu ở SQL vì driver gửi String dưới dạng varchar. */
	@ColumnTransformer(write = "?::jsonb")
	@Column(nullable = false, columnDefinition = "jsonb") private String bodyJson;
	@Column(nullable = false, columnDefinition = "text") private String bodyHtml;
	private UUID coverMediaId;
	@Enumerated(EnumType.STRING) @Column(nullable = false) private BlogVisibility visibility;
	@Enumerated(EnumType.STRING) @Column(nullable = false) private BlogStatus status;
	@Column(nullable = false) private short readingTimeMin;
	/** Counter phi chuẩn hoá chỉ tăng/giảm bằng UPDATE nguyên tử, entity không bao giờ ghi đè. */
	@Column(insertable = false, updatable = false) private int viewCount;
	@Column(insertable = false, updatable = false) private int commentCount;
	@Column(insertable = false, updatable = false) private int reactionCount;
	private Instant submittedAt;
	private Instant publishedAt;
	private Instant archivedAt;
	private Instant deletedAt;
	private UUID deletedBy;
	protected Blog() {}
	Blog(UUID tenantId, UUID authorUserId, String slug) {
		this.tenantId = tenantId; this.authorUserId = authorUserId; this.slug = slug; this.status = BlogStatus.DRAFT;
	}
	void edit(String title, String summary, String bodyJson, String bodyHtml, short readingTimeMin, UUID categoryId,
			UUID coverMediaId, BlogVisibility visibility) {
		this.title = title; this.summary = summary; this.bodyJson = bodyJson; this.bodyHtml = bodyHtml;
		this.readingTimeMin = readingTimeMin; this.categoryId = categoryId; this.coverMediaId = coverMediaId;
		this.visibility = visibility;
		// Sửa bài bị từ chối là bắt đầu một vòng duyệt mới từ bản nháp.
		if (status == BlogStatus.REJECTED) status = BlogStatus.DRAFT;
	}
	/** Slug chỉ đổi theo tiêu đề khi bài chưa từng xuất bản, để link đã chia sẻ không chết. */
	void reslug(String slug) { this.slug = slug; }
	void submit(Instant now) { status = BlogStatus.PENDING_REVIEW; submittedAt = now; }
	void withdraw() { status = BlogStatus.DRAFT; submittedAt = null; }
	/** Xuất bản lại sau khi sửa giữ ngày xuất bản đầu tiên để thứ tự danh sách không bị đảo. */
	void publish(Instant now) {
		status = BlogStatus.PUBLISHED;
		if (publishedAt == null) publishedAt = now;
	}
	void reject() { status = BlogStatus.REJECTED; }
	void archive(Instant now) { status = BlogStatus.ARCHIVED; archivedAt = now; }
	void delete(UUID by, Instant now) { deletedAt = now; deletedBy = by; }
	boolean isAuthor(UUID userId) { return authorUserId.equals(userId); }
	/** Người ngoài chỉ đọc bài PUBLIC đã ra mắt; bài lưu trữ vẫn mở được để link đã chia sẻ không chết. */
	boolean isPubliclyReadable() {
		return visibility == BlogVisibility.PUBLIC && (status == BlogStatus.PUBLISHED || status == BlogStatus.ARCHIVED);
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getAuthorUserId() { return authorUserId; }
	public UUID getCategoryId() { return categoryId; }
	public String getTitle() { return title; }
	public String getSlug() { return slug; }
	public String getSummary() { return summary; }
	public String getBodyJson() { return bodyJson; }
	public String getBodyHtml() { return bodyHtml; }
	public UUID getCoverMediaId() { return coverMediaId; }
	public BlogVisibility getVisibility() { return visibility; }
	public BlogStatus getStatus() { return status; }
	public short getReadingTimeMin() { return readingTimeMin; }
	public int getViewCount() { return viewCount; }
	public int getCommentCount() { return commentCount; }
	public int getReactionCount() { return reactionCount; }
	public Instant getSubmittedAt() { return submittedAt; }
	public Instant getPublishedAt() { return publishedAt; }
	public Instant getArchivedAt() { return archivedAt; }
}

@Entity
@Table(name = "blog_media")
class BlogMedia extends BaseEntity {
	static final int MAX_PER_BLOG = 30;
	@Column(nullable = false, updatable = false) private UUID blogId;
	@Column(nullable = false, updatable = false) private UUID fileId;
	@Column(nullable = false, updatable = false) private String fileName;
	@Column(nullable = false, updatable = false) private String contentType;
	@Column(nullable = false, updatable = false) private long sizeBytes;
	protected BlogMedia() {}
	BlogMedia(UUID blogId, UUID fileId, String fileName, String contentType, long sizeBytes) {
		this.blogId = blogId; this.fileId = fileId; this.fileName = fileName; this.contentType = contentType; this.sizeBytes = sizeBytes;
	}
	public UUID getBlogId() { return blogId; }
	UUID getFileId() { return fileId; }
	public String getFileName() { return fileName; }
	public String getContentType() { return contentType; }
	public long getSizeBytes() { return sizeBytes; }
}

@Entity
@Table(name = "blog_tags")
class BlogTag extends BaseEntity {
	@Column(nullable = false, updatable = false) private UUID blogId;
	@Column(nullable = false, updatable = false) private UUID tagId;
	protected BlogTag() {}
	BlogTag(UUID blogId, UUID tagId) { this.blogId = blogId; this.tagId = tagId; }
	public UUID getBlogId() { return blogId; }
	public UUID getTagId() { return tagId; }
}

/** Bất biến: snapshot không bao giờ sửa, chỉ thêm version mới. */
@Entity
@Table(name = "blog_revisions")
class BlogRevision extends BaseEntity {
	@Column(nullable = false, updatable = false) private UUID blogId;
	@Column(nullable = false, updatable = false) private int versionNo;
	@Column(nullable = false, updatable = false) private String title;
	@Column(updatable = false) private String summary;
	@ColumnTransformer(write = "?::jsonb")
	@Column(nullable = false, updatable = false, columnDefinition = "jsonb") private String bodyJson;
	@Column(nullable = false, updatable = false) private UUID createdBy;
	protected BlogRevision() {}
	BlogRevision(Blog blog, int versionNo, UUID createdBy) {
		this.blogId = blog.getId(); this.versionNo = versionNo; this.title = blog.getTitle(); this.summary = blog.getSummary();
		this.bodyJson = blog.getBodyJson(); this.createdBy = createdBy;
	}
	public UUID getBlogId() { return blogId; }
	public int getVersionNo() { return versionNo; }
	public String getTitle() { return title; }
	public String getSummary() { return summary; }
	public String getBodyJson() { return bodyJson; }
	public UUID getCreatedBy() { return createdBy; }
}

@Entity
@Table(name = "blog_reviews")
class BlogReview extends BaseEntity {
	static final int MAX_COMMENT_LENGTH = 2000;
	@Column(nullable = false, updatable = false) private UUID blogId;
	/** Bản đã được duyệt/từ chối — bài bị khoá sửa khi chờ duyệt nên revision này đúng là thứ người duyệt đã đọc. */
	@Column(nullable = false, updatable = false) private UUID revisionId;
	@Column(nullable = false, updatable = false) private UUID reviewerId;
	@Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private ReviewDecision decision;
	@Column(updatable = false) private String comment;
	protected BlogReview() {}
	BlogReview(UUID blogId, UUID revisionId, UUID reviewerId, ReviewDecision decision, String comment) {
		this.blogId = blogId; this.revisionId = revisionId; this.reviewerId = reviewerId; this.decision = decision; this.comment = comment;
	}
	public UUID getBlogId() { return blogId; }
	public UUID getRevisionId() { return revisionId; }
	public UUID getReviewerId() { return reviewerId; }
	public ReviewDecision getDecision() { return decision; }
	public String getComment() { return comment; }
}

@Entity
@Table(name = "blog_categories")
class BlogCategory extends BaseEntity {
	static final int MAX_NAME_LENGTH = 100;
	@Column(nullable = false, updatable = false) private UUID tenantId;
	@Column(nullable = false) private String name;
	@Column(nullable = false) private String slug;
	@Column(nullable = false) private int sortOrder;
	@Column(nullable = false) private boolean active = true;
	protected BlogCategory() {}
	BlogCategory(UUID tenantId, String name, String slug, int sortOrder) {
		this.tenantId = tenantId; this.name = name; this.slug = slug; this.sortOrder = sortOrder;
	}
	void update(String name, String slug, int sortOrder, boolean active) {
		this.name = name; this.slug = slug; this.sortOrder = sortOrder; this.active = active;
	}
	public UUID getTenantId() { return tenantId; }
	public String getName() { return name; }
	public String getSlug() { return slug; }
	public int getSortOrder() { return sortOrder; }
	public boolean isActive() { return active; }
}
