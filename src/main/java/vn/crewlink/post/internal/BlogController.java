package vn.crewlink.post.internal;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import static vn.crewlink.post.PostPermissions.BLOG_CREATE;
import static vn.crewlink.post.PostPermissions.BLOG_DELETE_OWN;
import static vn.crewlink.post.PostPermissions.BLOG_MANAGE;
import static vn.crewlink.post.PostPermissions.BLOG_PUBLISH;
import static vn.crewlink.post.PostPermissions.BLOG_READ;
import static vn.crewlink.post.PostPermissions.BLOG_REVIEW;
import static vn.crewlink.post.PostPermissions.BLOG_UPDATE_OWN;
import static vn.crewlink.post.PostPermissions.CONTENT_INTERACT;

/**
 * {@code @PreAuthorize} chỉ kiểm tra có permission; tác giả/người duyệt/người quản lý và trạng thái hợp lệ do
 * {@link BlogService} kiểm.
 */
@RestController
@RequestMapping("/api/blogs/tenants/{tenantId}")
class BlogController {
	private final BlogService service;
	private final InteractionService interactions;
	BlogController(BlogService service, InteractionService interactions) { this.service = service; this.interactions = interactions; }

	@GetMapping("/blogs")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	BlogPage list(@PathVariable UUID tenantId, @RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit,
			@RequestParam(required = false) UUID categoryId, @RequestParam(required = false) String tag,
			@RequestParam(required = false) String q) {
		return service.list(tenantId, before, limit, categoryId, tag, q);
	}

	@GetMapping("/blogs/mine")
	@PreAuthorize("hasAuthority('" + BLOG_CREATE + "')")
	BlogPage mine(@PathVariable UUID tenantId, @RequestParam(required = false) BlogStatus status,
			@RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit) {
		return service.mine(tenantId, status, before, limit);
	}

	@GetMapping("/blogs/review-queue")
	@PreAuthorize("hasAuthority('" + BLOG_REVIEW + "')")
	ReviewQueuePage reviewQueue(@PathVariable UUID tenantId, @RequestParam(required = false) UUID after,
			@RequestParam(required = false) Integer limit) {
		return service.reviewQueue(tenantId, after, limit);
	}

	@GetMapping("/blogs/{blogId}")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	BlogView get(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.get(tenantId, blogId); }

	@GetMapping("/blogs/by-slug/{slug}")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	BlogView getBySlug(@PathVariable UUID tenantId, @PathVariable String slug) { return service.getBySlug(tenantId, slug); }

	@PostMapping("/blogs")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + BLOG_CREATE + "')")
	BlogView create(@PathVariable UUID tenantId, @Valid @RequestBody BlogRequest request) { return service.create(tenantId, request); }

	@PutMapping("/blogs/{blogId}")
	@PreAuthorize("hasAuthority('" + BLOG_UPDATE_OWN + "')")
	BlogView update(@PathVariable UUID tenantId, @PathVariable UUID blogId, @Valid @RequestBody BlogRequest request) {
		return service.update(tenantId, blogId, request);
	}

	@DeleteMapping("/blogs/{blogId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAnyAuthority('" + BLOG_DELETE_OWN + "', '" + BLOG_MANAGE + "')")
	void delete(@PathVariable UUID tenantId, @PathVariable UUID blogId) { service.delete(tenantId, blogId); }

	@PostMapping("/blogs/{blogId}/submit")
	@PreAuthorize("hasAuthority('" + BLOG_UPDATE_OWN + "')")
	BlogView submit(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.submit(tenantId, blogId); }

	@PostMapping("/blogs/{blogId}/withdraw")
	@PreAuthorize("hasAuthority('" + BLOG_UPDATE_OWN + "')")
	BlogView withdraw(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.withdraw(tenantId, blogId); }

	@PostMapping("/blogs/{blogId}/publish")
	@PreAuthorize("hasAuthority('" + BLOG_PUBLISH + "')")
	BlogView publish(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.publish(tenantId, blogId); }

	@PostMapping("/blogs/{blogId}/approve")
	@PreAuthorize("hasAuthority('" + BLOG_REVIEW + "')")
	BlogView approve(@PathVariable UUID tenantId, @PathVariable UUID blogId,
			@Valid @RequestBody(required = false) ApproveRequest request) {
		return service.approve(tenantId, blogId, request);
	}

	@PostMapping("/blogs/{blogId}/reject")
	@PreAuthorize("hasAuthority('" + BLOG_REVIEW + "')")
	BlogView reject(@PathVariable UUID tenantId, @PathVariable UUID blogId, @Valid @RequestBody RejectRequest request) {
		return service.reject(tenantId, blogId, request);
	}

	@PostMapping("/blogs/{blogId}/archive")
	@PreAuthorize("hasAnyAuthority('" + BLOG_UPDATE_OWN + "', '" + BLOG_MANAGE + "')")
	BlogView archive(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.archive(tenantId, blogId); }

	@GetMapping("/blogs/{blogId}/revisions")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	List<RevisionView> revisions(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.revisions(tenantId, blogId); }

	@GetMapping("/blogs/{blogId}/reviews")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	List<ReviewView> reviews(@PathVariable UUID tenantId, @PathVariable UUID blogId) { return service.reviews(tenantId, blogId); }

	/** Ảnh bìa/ảnh nhúng (jpg, png, gif, webp) ≤ 10 MB, tối đa 30 ảnh/blog; chỉ tác giả. */
	@PostMapping(value = "/blogs/{blogId}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + BLOG_UPDATE_OWN + "')")
	BlogMediaView addMedia(@PathVariable UUID tenantId, @PathVariable UUID blogId, @RequestParam("file") MultipartFile file) throws IOException {
		return service.addMedia(tenantId, blogId, file.getOriginalFilename(), file.getInputStream(), file.getSize());
	}

	@GetMapping("/blogs/{blogId}/media/{mediaId}/url")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	FileLink mediaLink(@PathVariable UUID tenantId, @PathVariable UUID blogId, @PathVariable UUID mediaId) {
		return service.mediaLink(tenantId, blogId, mediaId);
	}

	@GetMapping("/blogs/{blogId}/comments")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	CommentPage comments(@PathVariable UUID tenantId, @PathVariable UUID blogId, @RequestParam(required = false) UUID after,
			@RequestParam(required = false) Integer limit) {
		return interactions.comments(TargetType.BLOG, tenantId, blogId, after, limit);
	}

	@PostMapping("/blogs/{blogId}/comments")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	CommentView comment(@PathVariable UUID tenantId, @PathVariable UUID blogId, @Valid @RequestBody CommentRequest request) {
		return interactions.comment(TargetType.BLOG, tenantId, blogId, request);
	}

	@PutMapping("/blogs/{blogId}/comments/{commentId}")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	CommentView editComment(@PathVariable UUID tenantId, @PathVariable UUID blogId, @PathVariable UUID commentId,
			@Valid @RequestBody CommentRequest request) {
		return interactions.editComment(TargetType.BLOG, tenantId, blogId, commentId, request);
	}

	@DeleteMapping("/blogs/{blogId}/comments/{commentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAnyAuthority('" + CONTENT_INTERACT + "', '" + BLOG_MANAGE + "')")
	void deleteComment(@PathVariable UUID tenantId, @PathVariable UUID blogId, @PathVariable UUID commentId) {
		interactions.deleteComment(TargetType.BLOG, tenantId, blogId, commentId);
	}

	@GetMapping("/blogs/{blogId}/reactions")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	ReactorPage reactors(@PathVariable UUID tenantId, @PathVariable UUID blogId, @RequestParam(required = false) ReactionType type,
			@RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit) {
		return interactions.reactors(TargetType.BLOG, tenantId, blogId, type, before, limit);
	}

	@PutMapping("/blogs/{blogId}/reactions")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	ReactionSummary react(@PathVariable UUID tenantId, @PathVariable UUID blogId, @Valid @RequestBody ReactionRequest request) {
		return interactions.react(TargetType.BLOG, tenantId, blogId, request.type());
	}

	@DeleteMapping("/blogs/{blogId}/reactions")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	ReactionSummary unreact(@PathVariable UUID tenantId, @PathVariable UUID blogId) {
		return interactions.unreact(TargetType.BLOG, tenantId, blogId);
	}

	@GetMapping("/categories")
	@PreAuthorize("hasAuthority('" + BLOG_READ + "')")
	List<CategoryView> categories(@PathVariable UUID tenantId, @RequestParam(required = false) String q) {
		return service.categories(tenantId, q);
	}

	@PostMapping("/categories")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + BLOG_MANAGE + "')")
	CategoryView createCategory(@PathVariable UUID tenantId, @Valid @RequestBody CategoryRequest request) {
		return service.createCategory(tenantId, request);
	}

	@PutMapping("/categories/{categoryId}")
	@PreAuthorize("hasAuthority('" + BLOG_MANAGE + "')")
	CategoryView updateCategory(@PathVariable UUID tenantId, @PathVariable UUID categoryId, @Valid @RequestBody CategoryRequest request) {
		return service.updateCategory(tenantId, categoryId, request);
	}
}
