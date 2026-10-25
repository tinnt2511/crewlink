package vn.crewlink.post.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Hồ sơ hiển thị tối thiểu của tác giả; cố ý không có phone/email để không lộ liên hệ cho cả công ty. */
record AuthorView(UUID id, String fullName, String avatarUrl) {
	static final String UNKNOWN_NAME = "Người dùng không tồn tại";

	static AuthorView unknown(UUID id) {
		return new AuthorView(id, UNKNOWN_NAME, null);
	}
}

record TagView(UUID id, String name, String slug) {}

/** URL có chữ ký HMAC, sống ngắn: client lấy lại khi hết hạn thay vì lưu lâu. */
record FileLink(String url, Instant expiresAt, String fileName, String contentType, long sizeBytes) {}

record CommentRequest(@NotBlank @Size(max = ContentComment.MAX_CONTENT_LENGTH) String content) {}

record CommentView(UUID id, TargetType targetType, UUID targetId, AuthorView author, String content, Instant editedAt,
		Instant createdAt) {}

/** {@code nextAfter} null khi đã hết bình luận; truyền lại làm tham số {@code after} để lấy trang kế. */
record CommentPage(List<CommentView> items, UUID nextAfter) {}

record ReactionRequest(@NotNull ReactionType type) {}

/** {@code total} là counter phi chuẩn hoá; {@code byType} chỉ chứa loại có ít nhất một lượt. */
record ReactionSummary(long total, Map<ReactionType, Long> byType, ReactionType myReaction) {}

record ReactorView(UUID id, AuthorView user, ReactionType type, Instant reactedAt) {}

/** {@code nextBefore} null khi đã hết; truyền lại làm tham số {@code before} để lấy trang kế. */
record ReactorPage(List<ReactorView> items, UUID nextBefore) {}
