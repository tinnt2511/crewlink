package vn.crewlink.post;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

/**
 * Mã quyền theo ADR-009, đổi sang dạng UPPER_SNAKE của repo ({@code post.update.own} → {@code POST_UPDATE_OWN}).
 * Phần ".any" không có mã riêng: sửa/xoá nội dung của người khác đi qua {@link #POST_MODERATE} / {@link #BLOG_MANAGE}.
 */
@Component
public class PostPermissions implements PermissionPatch {
	public static final String POST_READ = "POST_READ";
	public static final String POST_CREATE = "POST_CREATE";
	public static final String POST_UPDATE_OWN = "POST_UPDATE_OWN";
	public static final String POST_DELETE_OWN = "POST_DELETE_OWN";
	public static final String POST_MODERATE = "POST_MODERATE";
	public static final String BLOG_READ = "BLOG_READ";
	public static final String BLOG_CREATE = "BLOG_CREATE";
	public static final String BLOG_UPDATE_OWN = "BLOG_UPDATE_OWN";
	public static final String BLOG_DELETE_OWN = "BLOG_DELETE_OWN";
	public static final String BLOG_REVIEW = "BLOG_REVIEW";
	public static final String BLOG_PUBLISH = "BLOG_PUBLISH";
	public static final String BLOG_MANAGE = "BLOG_MANAGE";
	/** Bình luận và bày tỏ cảm xúc — ADR để phần này cho module Comments/Reactions nên không có mã tương ứng. */
	public static final String CONTENT_INTERACT = "CONTENT_INTERACT";
	@Override public String module() { return "post"; }
	@Override public List<PermissionDefinition> permissions() {
		Set<String> everyone = Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE);
		Set<String> moderators = Set.of(Roles.ADMIN, Roles.HR);
		return List.of(
				new PermissionDefinition(POST_READ, "Xem bảng tin công ty", everyone),
				new PermissionDefinition(POST_CREATE, "Đăng bài lên bảng tin", everyone),
				new PermissionDefinition(POST_UPDATE_OWN, "Sửa bài và tệp đính kèm của chính mình", everyone),
				new PermissionDefinition(POST_DELETE_OWN, "Gỡ bài của chính mình", everyone),
				new PermissionDefinition(POST_MODERATE, "Ẩn, gỡ, ghim bài và gỡ bình luận của người khác", moderators),
				new PermissionDefinition(BLOG_READ, "Xem blog đã xuất bản", everyone),
				new PermissionDefinition(BLOG_CREATE, "Viết blog (bản nháp)", everyone),
				new PermissionDefinition(BLOG_UPDATE_OWN, "Sửa, gửi duyệt, lưu trữ blog của chính mình", everyone),
				new PermissionDefinition(BLOG_DELETE_OWN, "Xoá blog của chính mình", everyone),
				new PermissionDefinition(BLOG_REVIEW, "Duyệt / từ chối blog trong hàng chờ", moderators),
				new PermissionDefinition(BLOG_PUBLISH, "Tự xuất bản blog của mình, bỏ qua bước duyệt", moderators),
				new PermissionDefinition(BLOG_MANAGE, "Quản lý toàn bộ blog: xoá, lưu trữ, chuyên mục, gỡ bình luận", Set.of(Roles.ADMIN)),
				new PermissionDefinition(CONTENT_INTERACT, "Bình luận và bày tỏ cảm xúc trên bài viết/blog", everyone));
	}
}
