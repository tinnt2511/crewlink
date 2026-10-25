package vn.crewlink.post.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Truy vấn danh sách có nhiều bộ lọc tuỳ chọn: ghép SQL theo bộ lọc có mặt thay vì một câu với tham số null, để
 * Postgres không phải đoán kiểu tham số null và planner dùng đúng index. Chỉ trả id đã sắp xếp; service nạp entity.
 * Cursor (ADR-008) so sánh theo cặp (thời điểm, id) để không bỏ sót bản ghi cùng thời điểm khi cuộn.
 */
@Component
class ContentQueries {
	private final NamedParameterJdbcTemplate jdbc;
	ContentQueries(JdbcTemplate jdbc) { this.jdbc = new NamedParameterJdbcTemplate(jdbc); }

	record PostFilter(UUID groupId, UUID authorId, String tagSlug, UUID before, boolean pinnedOnly) {}

	List<UUID> posts(UUID tenantId, ContentAccess.Viewer viewer, PostFilter filter, int limit) {
		var params = new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("me", viewer.userId()).addValue("limit", limit);
		StringBuilder sql = new StringBuilder("""
				SELECT p.id FROM posts p
				WHERE p.tenant_id = :tenantId AND p.deleted_at IS NULL
				  AND (p.status = 'PUBLISHED' OR p.author_user_id = :me)
				""");
		// Bảng tin không trộn bài PRIVATE của người khác kể cả với người kiểm duyệt; họ vẫn mở trực tiếp được.
		sql.append("  AND (p.author_user_id = :me OR p.visibility = 'COMPANY' OR (p.visibility = 'GROUP' AND ")
				.append(groupClause("p", viewer, params)).append("))\n");
		if (filter.groupId() != null) {
			sql.append("  AND p.group_id = :groupId\n");
			params.addValue("groupId", filter.groupId());
		}
		if (filter.authorId() != null) {
			sql.append("  AND p.author_user_id = :authorId\n");
			params.addValue("authorId", filter.authorId());
		}
		if (filter.tagSlug() != null) {
			sql.append("  AND EXISTS (SELECT 1 FROM post_tags pt JOIN tags t ON t.id = pt.tag_id WHERE pt.post_id = p.id AND t.slug = :tag)\n");
			params.addValue("tag", filter.tagSlug());
		}
		if (filter.pinnedOnly()) {
			sql.append("  AND p.pinned_at IS NOT NULL\nORDER BY p.pinned_at DESC, p.id DESC\n");
		} else {
			if (filter.before() != null) {
				sql.append("  AND (p.created_at, p.id) < (SELECT c.created_at, c.id FROM posts c WHERE c.id = :before)\n");
				params.addValue("before", filter.before());
			}
			sql.append("ORDER BY p.created_at DESC, p.id DESC\n");
		}
		sql.append("LIMIT :limit");
		return jdbc.queryForList(sql.toString(), params, UUID.class);
	}

	record BlogFilter(UUID categoryId, String tagSlug, String query, UUID before) {}

	/** Blog đã xuất bản, mới xuất bản trước. */
	List<UUID> publishedBlogs(UUID tenantId, ContentAccess.Viewer viewer, BlogFilter filter, int limit) {
		var params = new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("me", viewer.userId()).addValue("limit", limit);
		StringBuilder sql = new StringBuilder("""
				SELECT b.id FROM blogs b
				WHERE b.tenant_id = :tenantId AND b.deleted_at IS NULL AND b.status = 'PUBLISHED'
				""");
		sql.append("  AND (b.author_user_id = :me OR b.visibility = 'COMPANY' OR (b.visibility = 'GROUP' AND ")
				.append(groupClause("b", viewer, params)).append("))\n");
		if (filter.categoryId() != null) {
			sql.append("  AND b.category_id = :categoryId\n");
			params.addValue("categoryId", filter.categoryId());
		}
		if (filter.tagSlug() != null) {
			sql.append("  AND EXISTS (SELECT 1 FROM blog_tags bt JOIN tags t ON t.id = bt.tag_id WHERE bt.blog_id = b.id AND t.slug = :tag)\n");
			params.addValue("tag", filter.tagSlug());
		}
		if (filter.query() != null) {
			// Biểu thức phải trùng với index ix_blogs_search để full-text dùng được index.
			sql.append("  AND to_tsvector('simple', b.title || ' ' || coalesce(b.summary, '')) @@ plainto_tsquery('simple', :q)\n");
			params.addValue("q", filter.query());
		}
		if (filter.before() != null) {
			sql.append("  AND (b.published_at, b.id) < (SELECT c.published_at, c.id FROM blogs c WHERE c.id = :before)\n");
			params.addValue("before", filter.before());
		}
		sql.append("ORDER BY b.published_at DESC, b.id DESC\nLIMIT :limit");
		return jdbc.queryForList(sql.toString(), params, UUID.class);
	}

	/** Blog của chính tác giả ở mọi trạng thái, mới tạo trước. */
	List<UUID> authorBlogs(UUID tenantId, UUID authorId, BlogStatus status, UUID before, int limit) {
		var params = new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("me", authorId).addValue("limit", limit);
		StringBuilder sql = new StringBuilder("""
				SELECT b.id FROM blogs b
				WHERE b.tenant_id = :tenantId AND b.author_user_id = :me AND b.deleted_at IS NULL
				""");
		if (status != null) {
			sql.append("  AND b.status = :status\n");
			params.addValue("status", status.name());
		}
		if (before != null) {
			sql.append("  AND (b.created_at, b.id) < (SELECT c.created_at, c.id FROM blogs c WHERE c.id = :before)\n");
			params.addValue("before", before);
		}
		sql.append("ORDER BY b.created_at DESC, b.id DESC\nLIMIT :limit");
		return jdbc.queryForList(sql.toString(), params, UUID.class);
	}

	/** Hàng chờ duyệt theo thứ tự gửi (FIFO) để bài gửi trước được duyệt trước. */
	List<UUID> reviewQueue(UUID tenantId, UUID after, int limit) {
		var params = new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("limit", limit);
		StringBuilder sql = new StringBuilder("""
				SELECT b.id FROM blogs b
				WHERE b.tenant_id = :tenantId AND b.deleted_at IS NULL AND b.status = 'PENDING_REVIEW'
				""");
		if (after != null) {
			sql.append("  AND (b.submitted_at, b.id) > (SELECT c.submitted_at, c.id FROM blogs c WHERE c.id = :after)\n");
			params.addValue("after", after);
		}
		sql.append("ORDER BY b.submitted_at, b.id\nLIMIT :limit");
		return jdbc.queryForList(sql.toString(), params, UUID.class);
	}

	/** Người thả cảm xúc, mới nhất trước; {@code type} null là mọi loại. */
	List<UUID> reactions(TargetType targetType, UUID targetId, ReactionType type, UUID before, int limit) {
		var params = new MapSqlParameterSource().addValue("targetType", targetType.name()).addValue("targetId", targetId)
				.addValue("limit", limit);
		StringBuilder sql = new StringBuilder("""
				SELECT r.id FROM content_reactions r
				WHERE r.target_type = :targetType AND r.target_id = :targetId
				""");
		if (type != null) {
			sql.append("  AND r.reaction_type = :type\n");
			params.addValue("type", type.name());
		}
		if (before != null) {
			sql.append("  AND (r.created_at, r.id) < (SELECT c.created_at, c.id FROM content_reactions c WHERE c.id = :before)\n");
			params.addValue("before", before);
		}
		sql.append("ORDER BY r.created_at DESC, r.id DESC\nLIMIT :limit");
		return jdbc.queryForList(sql.toString(), params, UUID.class);
	}

	/** Người kiểm duyệt thấy bài GROUP của mọi đơn vị; người khác chỉ thấy đơn vị mình và các đơn vị cha. */
	private static String groupClause(String alias, ContentAccess.Viewer viewer, MapSqlParameterSource params) {
		if (viewer.moderator()) return "TRUE";
		if (viewer.groups().isEmpty()) return "FALSE";
		params.addValue("groups", viewer.groups());
		return alias + ".group_id IN (:groups)";
	}
}
