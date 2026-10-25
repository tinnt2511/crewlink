package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/** {@code body} là tài liệu ProseMirror/TipTap ({@code type = doc}); server tự sinh HTML, không nhận HTML từ client. */
record BlogRequest(@NotBlank @Size(max = Blog.MAX_TITLE_LENGTH) String title,
		@Size(max = Blog.MAX_SUMMARY_LENGTH) String summary, @NotNull JsonNode body, UUID categoryId, UUID coverMediaId,
		Visibility visibility, UUID groupId,
		@Size(max = TagService.MAX_PER_ITEM) List<@NotBlank @Size(max = Tag.MAX_NAME_LENGTH) String> tags) {}

record ApproveRequest(@Size(max = BlogReview.MAX_COMMENT_LENGTH) String comment) {}

record RejectRequest(@NotBlank @Size(max = BlogReview.MAX_COMMENT_LENGTH) String reason) {}

record CategoryRequest(@NotBlank @Size(max = BlogCategory.MAX_NAME_LENGTH) String name, Integer sortOrder, Boolean active) {}

record CategoryView(UUID id, String name, String slug, int sortOrder, boolean active) {}

record BlogMediaView(UUID id, String fileName, String contentType, long sizeBytes) {}

record ReviewView(UUID id, UUID revisionId, AuthorView reviewer, ReviewDecision decision, String comment, Instant createdAt) {}

record RevisionView(UUID id, int versionNo, String title, String summary, JsonNode body, AuthorView createdBy, Instant createdAt) {}

/** Dòng danh sách: không kèm nội dung để trang danh sách nhẹ. */
record BlogSummaryView(UUID id, UUID tenantId, AuthorView author, String title, String slug, String summary,
		UUID coverMediaId, CategoryView category, List<TagView> tags, Visibility visibility, UUID groupId, BlogStatus status,
		int readingTimeMin, long viewCount, long commentCount, ReactionSummary reactions, Instant submittedAt,
		Instant publishedAt, Instant createdAt) {}

/**
 * {@code bodyHtml} đã an toàn để render; ảnh trong đó là {@code <img data-media-id>} cần đổi sang URL ký.
 * {@code lastReview} để tác giả thấy lý do bị từ chối.
 */
record BlogView(UUID id, UUID tenantId, AuthorView author, String title, String slug, String summary, JsonNode body,
		String bodyHtml, UUID coverMediaId, List<BlogMediaView> media, CategoryView category, List<TagView> tags,
		Visibility visibility, UUID groupId, BlogStatus status, int readingTimeMin, long viewCount, long commentCount,
		ReactionSummary reactions, ReviewView lastReview, Instant submittedAt, Instant publishedAt, Instant archivedAt,
		Instant createdAt, Instant updatedAt) {}

record BlogPage(List<BlogSummaryView> items, UUID nextBefore) {}

record ReviewQueuePage(List<BlogSummaryView> items, UUID nextAfter) {}
