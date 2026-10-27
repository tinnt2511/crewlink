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
import static vn.crewlink.post.PostPermissions.BLOG_READ;
import static vn.crewlink.post.PostPermissions.CONTENT_INTERACT;
import static vn.crewlink.post.PostPermissions.POST_CREATE;
import static vn.crewlink.post.PostPermissions.POST_DELETE_OWN;
import static vn.crewlink.post.PostPermissions.POST_MODERATE;
import static vn.crewlink.post.PostPermissions.POST_READ;
import static vn.crewlink.post.PostPermissions.POST_UPDATE_OWN;

/**
 * {@code @PreAuthorize} chỉ kiểm tra có permission; việc người dùng có thuộc công ty, có xem được bài theo
 * visibility, là tác giả hay người kiểm duyệt, do {@link ContentAccess} kiểm trong service.
 */
@RestController
@RequestMapping("/api/posts/tenants/{tenantId}")
class PostController {
	private final PostService service;
	private final InteractionService interactions;
	PostController(PostService service, InteractionService interactions) { this.service = service; this.interactions = interactions; }

	@GetMapping("/posts")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	PostPage feed(@PathVariable UUID tenantId, @RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit,
			@RequestParam(required = false) UUID groupId, @RequestParam(required = false) UUID authorId,
			@RequestParam(required = false) String tag) {
		return service.feed(tenantId, before, limit, groupId, authorId, tag);
	}

	@GetMapping("/posts/pinned")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	List<PostView> pinned(@PathVariable UUID tenantId) { return service.pinned(tenantId); }

	@GetMapping("/posts/{postId}")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	PostView get(@PathVariable UUID tenantId, @PathVariable UUID postId) { return service.get(tenantId, postId); }

	@PostMapping("/posts")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + POST_CREATE + "')")
	PostView create(@PathVariable UUID tenantId, @Valid @RequestBody PostRequest request) { return service.create(tenantId, request); }

	@PutMapping("/posts/{postId}")
	@PreAuthorize("hasAuthority('" + POST_UPDATE_OWN + "')")
	PostView update(@PathVariable UUID tenantId, @PathVariable UUID postId, @Valid @RequestBody PostRequest request) {
		return service.update(tenantId, postId, request);
	}

	@DeleteMapping("/posts/{postId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAnyAuthority('" + POST_DELETE_OWN + "', '" + POST_MODERATE + "')")
	void delete(@PathVariable UUID tenantId, @PathVariable UUID postId) { service.delete(tenantId, postId); }

	/** Ảnh (jpg, png, gif, webp) hoặc tệp văn phòng ≤ 10 MB, tối đa 10 tệp/bài; chỉ tác giả. */
	@PostMapping(value = "/posts/{postId}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + POST_UPDATE_OWN + "')")
	PostMediaView addMedia(@PathVariable UUID tenantId, @PathVariable UUID postId, @RequestParam("file") MultipartFile file) throws IOException {
		return service.addMedia(tenantId, postId, file.getOriginalFilename(), file.getInputStream(), file.getSize());
	}

	@DeleteMapping("/posts/{postId}/media/{mediaId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + POST_UPDATE_OWN + "')")
	void removeMedia(@PathVariable UUID tenantId, @PathVariable UUID postId, @PathVariable UUID mediaId) {
		service.removeMedia(tenantId, postId, mediaId);
	}

	/** URL có chữ ký sống 10 phút cho <img>/tải về — thẻ img không gửi được header Authorization. */
	@GetMapping("/posts/{postId}/media/{mediaId}/url")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	FileLink mediaLink(@PathVariable UUID tenantId, @PathVariable UUID postId, @PathVariable UUID mediaId) {
		return service.mediaLink(tenantId, postId, mediaId);
	}

	@PutMapping("/posts/{postId}/pin")
	@PreAuthorize("hasAuthority('" + POST_MODERATE + "')")
	PostView pin(@PathVariable UUID tenantId, @PathVariable UUID postId) { return service.pin(tenantId, postId); }

	@DeleteMapping("/posts/{postId}/pin")
	@PreAuthorize("hasAuthority('" + POST_MODERATE + "')")
	PostView unpin(@PathVariable UUID tenantId, @PathVariable UUID postId) { return service.unpin(tenantId, postId); }

	@PutMapping("/posts/{postId}/hide")
	@PreAuthorize("hasAuthority('" + POST_MODERATE + "')")
	PostView hide(@PathVariable UUID tenantId, @PathVariable UUID postId, @Valid @RequestBody HideRequest request) {
		return service.hide(tenantId, postId, request);
	}

	@DeleteMapping("/posts/{postId}/hide")
	@PreAuthorize("hasAuthority('" + POST_MODERATE + "')")
	PostView unhide(@PathVariable UUID tenantId, @PathVariable UUID postId) { return service.unhide(tenantId, postId); }

	@GetMapping("/posts/{postId}/comments")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	CommentPage comments(@PathVariable UUID tenantId, @PathVariable UUID postId, @RequestParam(required = false) UUID after,
			@RequestParam(required = false) Integer limit) {
		return interactions.comments(TargetType.POST, tenantId, postId, after, limit);
	}

	@PostMapping("/posts/{postId}/comments")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	CommentView comment(@PathVariable UUID tenantId, @PathVariable UUID postId, @Valid @RequestBody CommentRequest request) {
		return interactions.comment(TargetType.POST, tenantId, postId, request);
	}

	@PutMapping("/posts/{postId}/comments/{commentId}")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	CommentView editComment(@PathVariable UUID tenantId, @PathVariable UUID postId, @PathVariable UUID commentId,
			@Valid @RequestBody CommentRequest request) {
		return interactions.editComment(TargetType.POST, tenantId, postId, commentId, request);
	}

	@DeleteMapping("/posts/{postId}/comments/{commentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAnyAuthority('" + CONTENT_INTERACT + "', '" + POST_MODERATE + "')")
	void deleteComment(@PathVariable UUID tenantId, @PathVariable UUID postId, @PathVariable UUID commentId) {
		interactions.deleteComment(TargetType.POST, tenantId, postId, commentId);
	}

	@GetMapping("/posts/{postId}/reactions")
	@PreAuthorize("hasAuthority('" + POST_READ + "')")
	ReactorPage reactors(@PathVariable UUID tenantId, @PathVariable UUID postId, @RequestParam(required = false) ReactionType type,
			@RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit) {
		return interactions.reactors(TargetType.POST, tenantId, postId, type, before, limit);
	}

	/** Đặt/đổi cảm xúc; gửi lại cùng loại không lỗi để client retry được. */
	@PutMapping("/posts/{postId}/reactions")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	ReactionSummary react(@PathVariable UUID tenantId, @PathVariable UUID postId, @Valid @RequestBody ReactionRequest request) {
		return interactions.react(TargetType.POST, tenantId, postId, request.type());
	}

	@DeleteMapping("/posts/{postId}/reactions")
	@PreAuthorize("hasAuthority('" + CONTENT_INTERACT + "')")
	ReactionSummary unreact(@PathVariable UUID tenantId, @PathVariable UUID postId) {
		return interactions.unreact(TargetType.POST, tenantId, postId);
	}

	/** Gợi ý tag khi gõ, dùng chung cho post và blog. */
	@GetMapping("/tags")
	@PreAuthorize("hasAnyAuthority('" + POST_READ + "', '" + BLOG_READ + "')")
	List<TagView> tags(@PathVariable UUID tenantId, @RequestParam(required = false) String q, @RequestParam(required = false) Integer limit) {
		return service.searchTags(tenantId, q, limit);
	}
}
