package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code visibility} bỏ trống là COMPANY; {@code tags} là tên hiển thị, tag chưa có sẽ được tạo. */
record PostRequest(@NotBlank @Size(max = Post.MAX_CONTENT_LENGTH) String content, Visibility visibility, UUID groupId,
		@Size(max = TagService.MAX_PER_ITEM) List<@NotBlank @Size(max = Tag.MAX_NAME_LENGTH) String> tags) {}

/** Lý do bắt buộc để tác giả biết vì sao bài bị ẩn. */
record HideRequest(@NotBlank @Size(max = Post.MAX_HIDDEN_REASON_LENGTH) String reason) {}

/** Không trả fileId: client chỉ lấy tệp qua GET .../media/{id}/url, nên tệp đã gỡ không còn đường xin link mới. */
record PostMediaView(UUID id, MediaKind kind, String fileName, String contentType, long sizeBytes, int sortOrder) {}

/** {@code hiddenReason} chỉ có khi bài bị ẩn — lúc đó chỉ tác giả và người kiểm duyệt còn xem được bài. */
record PostView(UUID id, UUID tenantId, AuthorView author, String content, Visibility visibility, UUID groupId,
		PostStatus status, List<TagView> tags, List<AuthorView> mentions, List<PostMediaView> media, long commentCount,
		ReactionSummary reactions, boolean pinned, Instant pinnedAt, boolean edited, Instant editedAt, String hiddenReason,
		Instant createdAt) {}

/** {@code nextBefore} null khi đã hết bài; truyền lại làm tham số {@code before} để lấy trang kế. */
record PostPage(List<PostView> items, UUID nextBefore) {}
