package vn.crewlink.post.internal;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.post.PostPermissions;
import vn.crewlink.storage.RecordFilePolicy;

/**
 * Ảnh của blog gắn với blog (owner_record_id = blog_id). Ai xem được blog thì xem được ảnh, chỉ tác giả gắn thêm
 * ảnh — STORAGE_READ/STORAGE_WRITE không dùng được vì nhân viên thường không có. Storage gọi policy này cả lúc lưu
 * lẫn lúc sinh signed URL.
 */
@Component
class BlogFilePolicy implements RecordFilePolicy {

	static final String MODULE = "BLOG";

	private final BlogRepository blogs;
	private final ContentAccess access;

	BlogFilePolicy(BlogRepository blogs, ContentAccess access) {
		this.blogs = blogs;
		this.access = access;
	}

	@Override
	public String module() {
		return MODULE;
	}

	@Override
	public boolean canRead(UUID tenantId, UUID blogId) {
		// Ảnh của bài công khai ai cũng ký link được, kể cả người không đăng nhập.
		if (blogs.findByIdAndTenantIdAndDeletedAtIsNull(blogId, tenantId).filter(Blog::isPubliclyReadable).isPresent()) return true;
		ContentAccess.Viewer viewer;
		try {
			viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		} catch (AccessDeniedException ex) {
			return false;
		}
		return blogs.findByIdAndTenantIdAndDeletedAtIsNull(blogId, tenantId).map(blog -> access.canRead(viewer, blog)).orElse(false);
	}

	@Override
	public boolean canWrite(UUID tenantId, UUID blogId) {
		return access.currentUser().filter(me -> blogs.findByIdAndTenantIdAndDeletedAtIsNull(blogId, tenantId)
				.map(blog -> blog.isAuthor(me)).orElse(false)).isPresent();
	}
}
