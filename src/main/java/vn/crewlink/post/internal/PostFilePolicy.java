package vn.crewlink.post.internal;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.post.PostPermissions;
import vn.crewlink.storage.RecordFilePolicy;

/**
 * Tệp của bài viết gắn với bài (owner_record_id = post_id). Ai xem được bài thì xem được tệp, chỉ tác giả gắn thêm
 * tệp — STORAGE_READ/STORAGE_WRITE không dùng được vì nhân viên thường không có. Storage gọi policy này cả lúc lưu
 * lẫn lúc sinh signed URL.
 */
@Component
class PostFilePolicy implements RecordFilePolicy {

	static final String MODULE = "POST";

	private final PostRepository posts;
	private final ContentAccess access;

	PostFilePolicy(PostRepository posts, ContentAccess access) {
		this.posts = posts;
		this.access = access;
	}

	@Override
	public String module() {
		return MODULE;
	}

	@Override
	public boolean canRead(UUID tenantId, UUID postId) {
		ContentAccess.Viewer viewer;
		try {
			viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		} catch (AccessDeniedException ex) {
			return false;
		}
		return posts.findByIdAndTenantIdAndDeletedAtIsNull(postId, tenantId).map(post -> access.canRead(viewer, post)).orElse(false);
	}

	@Override
	public boolean canWrite(UUID tenantId, UUID postId) {
		return access.currentUser().filter(me -> posts.findByIdAndTenantIdAndDeletedAtIsNull(postId, tenantId)
				.map(post -> post.isAuthor(me)).orElse(false)).isPresent();
	}
}
