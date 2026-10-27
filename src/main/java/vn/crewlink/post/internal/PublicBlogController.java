package vn.crewlink.post.internal;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Đọc blog PUBLIC cho người ngoài: path nằm trong {@code PUBLIC_PATHS} của SecurityConfig nên không cần JWT và không
 * có {@code @PreAuthorize}. Chỉ có thao tác đọc — bình luận/cảm xúc vẫn cần đăng nhập qua {@link BlogController}.
 */
@RestController
@RequestMapping("/api/public/blogs/tenants/{tenantId}")
class PublicBlogController {
	private final BlogService service;
	PublicBlogController(BlogService service) { this.service = service; }

	@GetMapping("/blogs")
	BlogPage list(@PathVariable UUID tenantId, @RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit,
			@RequestParam(required = false) UUID categoryId, @RequestParam(required = false) String tag,
			@RequestParam(required = false) String q) {
		return service.publicList(tenantId, before, limit, categoryId, tag, q);
	}

	@GetMapping("/blogs/{blogId}")
	BlogView get(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.publicGet(tenantId, blogId); }

	@GetMapping("/blogs/by-slug/{slug}")
	BlogView getBySlug(@PathVariable UUID tenantId, @PathVariable String slug) { return service.publicGetBySlug(tenantId, slug); }

	@GetMapping("/blogs/{blogId}/media/{mediaId}/url")
	FileLink mediaLink(@PathVariable UUID tenantId, @PathVariable UUID blogId, @PathVariable UUID mediaId) {
		return service.publicMediaLink(tenantId, blogId, mediaId);
	}
}
