package vn.crewlink.post.internal;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.post.PostPermissions;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;

/**
 * Vòng đời blog (ADR-004): tác giả viết nháp, gửi duyệt; người có BLOG_REVIEW duyệt/từ chối (không tự duyệt bài
 * mình); người có BLOG_PUBLISH tự xuất bản bài của mình. Mỗi lần gửi duyệt/xuất bản lưu một revision (ADR-005).
 */
@Service
class BlogService {
	static final int MAX_PAGE_SIZE = 50;
	static final int MAX_QUEUE_PAGE_SIZE = 100;
	static final Duration FILE_LINK_TTL = Duration.ofMinutes(10);
	/** Chừa chỗ cho hậu tố "-n" khi slug trùng mà vẫn trong giới hạn cột. */
	private static final int SLUG_BASE_LENGTH = Blog.MAX_SLUG_LENGTH - 10;

	private final BlogRepository blogs;
	private final BlogMediaRepository media;
	private final BlogTagRepository blogTags;
	private final BlogRevisionRepository revisions;
	private final BlogReviewRepository reviews;
	private final BlogCategoryRepository categories;
	private final ContentQueries queries;
	private final TagService tags;
	private final ReactionStats reactions;
	private final Authors authors;
	private final ContentMapper mapper;
	private final ContentAccess access;
	private final StorageService storage;
	private final AuditTrail audit;
	private final ObjectMapper json;
	BlogService(BlogRepository blogs, BlogMediaRepository media, BlogTagRepository blogTags, BlogRevisionRepository revisions,
			BlogReviewRepository reviews, BlogCategoryRepository categories, ContentQueries queries, TagService tags,
			ReactionStats reactions, Authors authors, ContentMapper mapper, ContentAccess access, StorageService storage,
			AuditTrail audit, ObjectMapper json) {
		this.blogs = blogs; this.media = media; this.blogTags = blogTags; this.revisions = revisions; this.reviews = reviews;
		this.categories = categories; this.queries = queries; this.tags = tags; this.reactions = reactions;
		this.authors = authors; this.mapper = mapper; this.access = access; this.storage = storage; this.audit = audit;
		this.json = json;
	}

	@Transactional(readOnly = true)
	BlogPage list(UUID tenantId, UUID beforeId, Integer limit, UUID categoryId, String tag, String query) {
		var viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		int size = ContentSupport.pageSize(limit, MAX_PAGE_SIZE);
		if (beforeId != null) {
			blogs.findById(beforeId).filter(b -> b.getTenantId().equals(tenantId) && b.getPublishedAt() != null)
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
		}
		var filter = new ContentQueries.BlogFilter(categoryId, TagService.filterSlug(tag), ContentSupport.trimToNull(query), beforeId);
		List<UUID> ids = queries.publishedBlogs(tenantId, filter, false, size + 1);
		boolean hasMore = ids.size() > size;
		List<Blog> page = load(hasMore ? ids.subList(0, size) : ids);
		return new BlogPage(summaries(viewer.userId(), page), hasMore ? page.get(page.size() - 1).getId() : null);
	}

	/** Bài của chính mình ở mọi trạng thái — nơi tác giả theo dõi nháp, chờ duyệt, bị từ chối. */
	@Transactional(readOnly = true)
	BlogPage mine(UUID tenantId, BlogStatus status, UUID beforeId, Integer limit) {
		UUID me = access.member(PostPermissions.BLOG_CREATE, tenantId);
		int size = ContentSupport.pageSize(limit, MAX_PAGE_SIZE);
		if (beforeId != null) {
			blogs.findById(beforeId).filter(b -> b.getTenantId().equals(tenantId) && b.isAuthor(me))
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
		}
		List<UUID> ids = queries.authorBlogs(tenantId, me, status, beforeId, size + 1);
		boolean hasMore = ids.size() > size;
		List<Blog> page = load(hasMore ? ids.subList(0, size) : ids);
		return new BlogPage(summaries(me, page), hasMore ? page.get(page.size() - 1).getId() : null);
	}

	@Transactional(readOnly = true)
	ReviewQueuePage reviewQueue(UUID tenantId, UUID afterId, Integer limit) {
		UUID me = access.member(PostPermissions.BLOG_REVIEW, tenantId);
		access.requireCompany(PostPermissions.BLOG_REVIEW, tenantId);
		int size = ContentSupport.pageSize(limit, MAX_QUEUE_PAGE_SIZE);
		if (afterId != null) {
			blogs.findById(afterId).filter(b -> b.getTenantId().equals(tenantId) && b.getSubmittedAt() != null)
					.orElseThrow(() -> new IllegalArgumentException("Tham số after không hợp lệ"));
		}
		List<UUID> ids = queries.reviewQueue(tenantId, afterId, size + 1);
		boolean hasMore = ids.size() > size;
		List<Blog> page = load(hasMore ? ids.subList(0, size) : ids);
		return new ReviewQueuePage(summaries(me, page), hasMore ? page.get(page.size() - 1).getId() : null);
	}

	/** Lượt xem chỉ tính khi người khác mở bài đã xuất bản; số trả về là trước lượt xem này. */
	@Transactional
	BlogView get(UUID tenantId, UUID blogId) {
		var viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		Blog blog = requireReadable(viewer, requireBlog(tenantId, blogId));
		return openForReading(viewer, blog);
	}

	@Transactional
	BlogView getBySlug(UUID tenantId, String slug) {
		var viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		Blog blog = blogs.findByTenantIdAndSlugAndDeletedAtIsNull(tenantId, slug)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy blog"));
		return openForReading(viewer, requireReadable(viewer, blog));
	}

	/**
	 * Trang blog công khai cho người ngoài: không cần đăng nhập, chỉ bài PUBLIC đã xuất bản. Cursor phải là bài
	 * công khai để không dò được bài nội bộ qua tham số before.
	 */
	@Transactional(readOnly = true)
	BlogPage publicList(UUID tenantId, UUID beforeId, Integer limit, UUID categoryId, String tag, String query) {
		int size = ContentSupport.pageSize(limit, MAX_PAGE_SIZE);
		if (beforeId != null) {
			blogs.findById(beforeId).filter(b -> b.getTenantId().equals(tenantId) && b.getPublishedAt() != null
					&& b.getVisibility() == BlogVisibility.PUBLIC)
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
		}
		var filter = new ContentQueries.BlogFilter(categoryId, TagService.filterSlug(tag), ContentSupport.trimToNull(query), beforeId);
		List<UUID> ids = queries.publishedBlogs(tenantId, filter, true, size + 1);
		boolean hasMore = ids.size() > size;
		List<Blog> page = load(hasMore ? ids.subList(0, size) : ids);
		return new BlogPage(summaries(null, page), hasMore ? page.get(page.size() - 1).getId() : null);
	}

	@Transactional
	BlogView publicGet(UUID tenantId, UUID blogId) {
		return openPublicly(requireBlog(tenantId, blogId));
	}

	@Transactional
	BlogView publicGetBySlug(UUID tenantId, String slug) {
		return openPublicly(blogs.findByTenantIdAndSlugAndDeletedAtIsNull(tenantId, slug)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy blog")));
	}

	/** Storage tự kiểm lại qua {@link BlogFilePolicy} nên link chỉ ký được cho ảnh của bài công khai. */
	@Transactional(readOnly = true)
	FileLink publicMediaLink(UUID tenantId, UUID blogId, UUID mediaId) {
		requirePublic(requireBlog(tenantId, blogId));
		return signedLink(blogId, mediaId);
	}

	@Transactional
	BlogView create(UUID tenantId, BlogRequest request) {
		var viewer = access.viewer(PostPermissions.BLOG_CREATE, PostPermissions.BLOG_MANAGE, tenantId);
		Blog blog = new Blog(tenantId, viewer.userId(), uniqueSlug(tenantId, request.title(), null));
		apply(tenantId, blog, request, Set.of());
		blogs.saveAndFlush(blog);
		syncTags(blog.getId(), tags.resolve(tenantId, request.tags()));
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.CREATED, Set.of("title", "body", "visibility"));
		return view(viewer.userId(), blog, true);
	}

	/**
	 * Sửa được khi nháp/bị từ chối (bị từ chối thì về nháp). Bài đang chờ duyệt phải rút lại trước để người duyệt
	 * không duyệt một bản khác với bản họ đã đọc. Bài đã xuất bản chỉ người có BLOG_PUBLISH sửa thẳng (lưu revision);
	 * slug chỉ đổi theo tiêu đề khi bài chưa từng xuất bản để link đã chia sẻ không chết.
	 */
	@Transactional
	BlogView update(UUID tenantId, UUID blogId, BlogRequest request) {
		var viewer = access.viewer(PostPermissions.BLOG_UPDATE_OWN, PostPermissions.BLOG_MANAGE, tenantId);
		Blog blog = lock(tenantId, blogId);
		requireAuthor(blog, viewer.userId());
		switch (blog.getStatus()) {
			case PENDING_REVIEW -> throw new BusinessConflictException("Bài đang chờ duyệt, hãy rút lại trước khi sửa");
			case ARCHIVED -> throw new BusinessConflictException("Bài đã lưu trữ, không sửa được");
			case PUBLISHED -> {
				if (!access.isMember(viewer.userId(), PostPermissions.BLOG_PUBLISH, tenantId))
					throw new AccessDeniedException("Bài đã xuất bản, cần quyền BLOG_PUBLISH để sửa trực tiếp");
			}
			default -> { }
		}
		boolean titleChanged = !request.title().strip().equals(blog.getTitle());
		apply(tenantId, blog, request, mediaIds(blog.getId()));
		if (titleChanged && blog.getPublishedAt() == null) blog.reslug(uniqueSlug(tenantId, blog.getTitle(), blog));
		syncTags(blog.getId(), tags.resolve(tenantId, request.tags()));
		if (blog.getStatus() == BlogStatus.PUBLISHED) snapshot(blog, viewer.userId());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.UPDATED, Set.of("title", "body", "visibility"));
		return view(viewer.userId(), blog, true);
	}

	@Transactional
	BlogView submit(UUID tenantId, UUID blogId) {
		UUID me = access.member(PostPermissions.BLOG_UPDATE_OWN, tenantId);
		Blog blog = lock(tenantId, blogId);
		requireAuthor(blog, me);
		if (blog.getStatus() != BlogStatus.DRAFT && blog.getStatus() != BlogStatus.REJECTED)
			throw new BusinessConflictException("Chỉ gửi duyệt được bản nháp hoặc bài bị từ chối");
		if (blog.getStatus() == BlogStatus.REJECTED) blog.withdraw();
		snapshot(blog, me);
		blog.submit(ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.SUBMITTED, Set.of("status"));
		return view(me, blog, true);
	}

	@Transactional
	BlogView withdraw(UUID tenantId, UUID blogId) {
		UUID me = access.member(PostPermissions.BLOG_UPDATE_OWN, tenantId);
		Blog blog = lock(tenantId, blogId);
		requireAuthor(blog, me);
		if (blog.getStatus() != BlogStatus.PENDING_REVIEW) throw new BusinessConflictException("Bài không ở trạng thái chờ duyệt");
		blog.withdraw();
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.WITHDRAWN, Set.of("status"));
		return view(me, blog, true);
	}

	/** Bỏ qua bước duyệt — chỉ cho bài của chính mình; duyệt bài người khác đi qua approve. */
	@Transactional
	BlogView publish(UUID tenantId, UUID blogId) {
		UUID me = access.member(PostPermissions.BLOG_PUBLISH, tenantId);
		Blog blog = lock(tenantId, blogId);
		requireAuthor(blog, me);
		switch (blog.getStatus()) {
			case PUBLISHED -> { return view(me, blog, true); }
			case ARCHIVED -> throw new BusinessConflictException("Bài đã lưu trữ, không xuất bản lại được");
			default -> { }
		}
		snapshot(blog, me);
		blog.publish(ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.PUBLISHED, Set.of("status", "publishedAt"));
		return view(me, blog, true);
	}

	@Transactional
	BlogView approve(UUID tenantId, UUID blogId, ApproveRequest request) {
		UUID me = requireReviewer(tenantId);
		Blog blog = lockPending(tenantId, blogId, me);
		reviews.save(new BlogReview(blog.getId(), latestRevision(blog).getId(), me, ReviewDecision.APPROVED,
				request == null ? null : ContentSupport.trimToNull(request.comment())));
		blog.publish(ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.APPROVED, Set.of("status", "publishedAt"));
		return view(me, blog, true);
	}

	@Transactional
	BlogView reject(UUID tenantId, UUID blogId, RejectRequest request) {
		UUID me = requireReviewer(tenantId);
		Blog blog = lockPending(tenantId, blogId, me);
		reviews.save(new BlogReview(blog.getId(), latestRevision(blog).getId(), me, ReviewDecision.REJECTED, request.reason().strip()));
		blog.reject();
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.REJECTED, Set.of("status"));
		return view(me, blog, true);
	}

	@Transactional
	BlogView archive(UUID tenantId, UUID blogId) {
		UUID me = access.requireCurrentUser();
		Blog blog = lock(tenantId, blogId);
		requireOwnerOrManager(blog, me, PostPermissions.BLOG_UPDATE_OWN, "lưu trữ");
		if (blog.getStatus() != BlogStatus.PUBLISHED) throw new BusinessConflictException("Chỉ lưu trữ được bài đã xuất bản");
		blog.archive(ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.ARCHIVED, Set.of("status", "archivedAt"));
		return view(me, blog, true);
	}

	@Transactional
	void delete(UUID tenantId, UUID blogId) {
		UUID me = access.requireCurrentUser();
		Blog blog = lock(tenantId, blogId);
		requireOwnerOrManager(blog, me, PostPermissions.BLOG_DELETE_OWN, "xoá");
		blog.delete(me, ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.BLOG, blog.getId(), AuditActions.DELETED, Set.of("deletedAt"));
	}

	@Transactional(readOnly = true)
	List<RevisionView> revisions(UUID tenantId, UUID blogId) {
		UUID me = access.member(PostPermissions.BLOG_READ, tenantId);
		Blog blog = requireBlog(tenantId, blogId);
		requireHistoryAccess(blog, me);
		List<BlogRevision> rows = revisions.findByBlogIdOrderByVersionNoDesc(blogId);
		Map<UUID, AuthorView> people = authors.of(rows.stream().map(BlogRevision::getCreatedBy).collect(Collectors.toSet()));
		return rows.stream().map(r -> mapper.toView(r, people.get(r.getCreatedBy()), json.readTree(r.getBodyJson()))).toList();
	}

	@Transactional(readOnly = true)
	List<ReviewView> reviews(UUID tenantId, UUID blogId) {
		UUID me = access.member(PostPermissions.BLOG_READ, tenantId);
		Blog blog = requireBlog(tenantId, blogId);
		requireHistoryAccess(blog, me);
		List<BlogReview> rows = reviews.findByBlogIdOrderByCreatedAtDesc(blogId);
		Map<UUID, AuthorView> people = authors.of(rows.stream().map(BlogReview::getReviewerId).collect(Collectors.toSet()));
		return rows.stream().map(r -> mapper.toView(r, people.get(r.getReviewerId()))).toList();
	}

	/** Ảnh bìa/ảnh nhúng ≤ 10 MB, tối đa 30 ảnh/blog; chỉ tác giả. */
	@Transactional
	BlogMediaView addMedia(UUID tenantId, UUID blogId, String fileName, InputStream data, long declaredSize) {
		UUID me = access.member(PostPermissions.BLOG_UPDATE_OWN, tenantId);
		Blog blog = lock(tenantId, blogId);
		requireAuthor(blog, me);
		if (blog.getStatus() == BlogStatus.ARCHIVED) throw new BusinessConflictException("Bài đã lưu trữ, không thêm ảnh được");
		if (media.countByBlogId(blogId) >= BlogMedia.MAX_PER_BLOG)
			throw new BusinessConflictException("Mỗi blog tối đa " + BlogMedia.MAX_PER_BLOG + " ảnh");
		byte[] bytes = ContentFiles.read(data, declaredSize);
		ContentFiles.Accepted accepted = ContentFiles.accept(fileName, bytes, false);
		StoredFileResponse stored = storage.storeForRecord(tenantId, accepted.displayName(), accepted.contentType(),
				new ByteArrayInputStream(bytes), FileCategory.MEDIA_IMAGE, BlogFilePolicy.MODULE, blog.getId(), me);
		return mapper.toView(media.save(new BlogMedia(blog.getId(), stored.id(), accepted.displayName(), stored.contentType(), stored.sizeBytes())));
	}

	@Transactional(readOnly = true)
	FileLink mediaLink(UUID tenantId, UUID blogId, UUID mediaId) {
		var viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		requireReadable(viewer, requireBlog(tenantId, blogId));
		return signedLink(blogId, mediaId);
	}

	private FileLink signedLink(UUID blogId, UUID mediaId) {
		BlogMedia item = media.findByIdAndBlogId(mediaId, blogId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy ảnh trong blog"));
		// Tính hạn trước khi ký để hạn báo cho client không muộn hơn hạn thật của chữ ký.
		Instant expiresAt = Instant.now().plus(FILE_LINK_TTL);
		String url = storage.generateSignedUrl(item.getFileId(), FILE_LINK_TTL);
		return new FileLink(url, expiresAt, item.getFileName(), item.getContentType(), item.getSizeBytes());
	}

	/**
	 * {@code q} so khớp không dấu bằng cách chuẩn hoá về slug rồi tìm chuỗi con trong slug của chuyên mục ("kiện" và
	 * "kien" đều khớp "Sự kiện"). Lọc trong bộ nhớ vì mỗi công ty chỉ có vài chục chuyên mục và vẫn phải giữ thứ tự
	 * sortOrder; q rỗng hoặc không có chữ/số thì trả cả danh sách.
	 */
	@Transactional(readOnly = true)
	List<CategoryView> categories(UUID tenantId, String query) {
		access.member(PostPermissions.BLOG_READ, tenantId);
		String needle = query == null ? "" : Slugs.of(query, BlogCategory.MAX_NAME_LENGTH + 20);
		return categories.findByTenantIdOrderBySortOrderAscNameAsc(tenantId).stream()
				.filter(category -> needle.isEmpty() || category.getSlug().contains(needle)).map(mapper::toView).toList();
	}

	@Transactional
	CategoryView createCategory(UUID tenantId, CategoryRequest request) {
		access.member(PostPermissions.BLOG_MANAGE, tenantId);
		access.requireCompany(PostPermissions.BLOG_MANAGE, tenantId);
		String name = request.name().strip();
		String slug = categorySlug(name);
		if (categories.existsByTenantIdAndSlug(tenantId, slug)) throw new BusinessConflictException("Chuyên mục đã tồn tại");
		BlogCategory category = new BlogCategory(tenantId, name, slug, request.sortOrder() == null ? 0 : request.sortOrder());
		if (Boolean.FALSE.equals(request.active())) category.update(name, slug, category.getSortOrder(), false);
		categories.save(category);
		audit.record(tenantId, AuditEntityTypes.BLOG_CATEGORY, category.getId(), AuditActions.CREATED, Set.of("name"));
		return mapper.toView(category);
	}

	/** Tắt chuyên mục thay vì xoá, để blog cũ vẫn giữ chuyên mục; blog mới không chọn được chuyên mục đã tắt. */
	@Transactional
	CategoryView updateCategory(UUID tenantId, UUID categoryId, CategoryRequest request) {
		access.member(PostPermissions.BLOG_MANAGE, tenantId);
		access.requireCompany(PostPermissions.BLOG_MANAGE, tenantId);
		BlogCategory category = categories.findByIdAndTenantId(categoryId, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy chuyên mục"));
		String name = request.name().strip();
		String slug = categorySlug(name);
		if (categories.existsByTenantIdAndSlugAndIdNot(tenantId, slug, categoryId)) throw new BusinessConflictException("Chuyên mục đã tồn tại");
		category.update(name, slug, request.sortOrder() == null ? category.getSortOrder() : request.sortOrder(),
				request.active() == null ? category.isActive() : request.active());
		audit.record(tenantId, AuditEntityTypes.BLOG_CATEGORY, category.getId(), AuditActions.UPDATED, Set.of("name", "sortOrder", "active"));
		return mapper.toView(category);
	}

	/** Đích bình luận/cảm xúc: chỉ blog đã xuất bản mới nhận tương tác mới; bài lưu trữ vẫn đọc được bình luận. */
	@Transactional(readOnly = true)
	InteractionTarget target(UUID tenantId, UUID blogId, boolean write) {
		var viewer = access.viewer(PostPermissions.BLOG_READ, PostPermissions.BLOG_MANAGE, tenantId);
		Blog blog = requireReadable(viewer, requireBlog(tenantId, blogId));
		if (write && blog.getStatus() != BlogStatus.PUBLISHED) throw new BusinessConflictException("Chỉ tương tác được với blog đã xuất bản");
		return new InteractionTarget(TargetType.BLOG, tenantId, blogId, viewer);
	}

	private BlogView openForReading(ContentAccess.Viewer viewer, Blog blog) {
		if (blog.getStatus() == BlogStatus.PUBLISHED && !blog.isAuthor(viewer.userId())) blogs.addView(blog.getId());
		return view(viewer.userId(), blog, canSeeHistory(blog, viewer.userId()));
	}

	/** Người ngoài không có danh tính nên mọi lượt mở đều tính; không trả lần duyệt cuối vì đó là thông tin nội bộ. */
	private BlogView openPublicly(Blog blog) {
		requirePublic(blog);
		if (blog.getStatus() == BlogStatus.PUBLISHED) blogs.addView(blog.getId());
		return view(null, blog, false);
	}

	/** Bài nội bộ trả 404 như không tồn tại, để người ngoài không biết công ty có bài đó. */
	private static Blog requirePublic(Blog blog) {
		if (!blog.isPubliclyReadable()) throw new NoSuchElementException("Không tìm thấy blog");
		return blog;
	}

	/** Validate và ghi nội dung; ảnh nhúng/ảnh bìa phải là ảnh đã tải lên chính blog này. */
	private void apply(UUID tenantId, Blog blog, BlogRequest request, Set<UUID> ownMedia) {
		BlogVisibility visibility = request.visibility() == null ? BlogVisibility.COMPANY : request.visibility();
		if (request.categoryId() != null && !Objects.equals(request.categoryId(), blog.getCategoryId())) {
			BlogCategory category = categories.findByIdAndTenantId(request.categoryId(), tenantId)
					.orElseThrow(() -> new IllegalArgumentException("Chuyên mục không thuộc công ty"));
			if (!category.isActive()) throw new IllegalArgumentException("Chuyên mục đã ngừng sử dụng");
		}
		String bodyJson = json.writeValueAsString(request.body());
		BlogBodyRenderer.Rendered rendered = BlogBodyRenderer.render(request.body(), bodyJson.length());
		if (!ownMedia.containsAll(rendered.mediaIds()))
			throw new IllegalArgumentException("Ảnh trong nội dung phải là ảnh đã tải lên blog này");
		if (request.coverMediaId() != null && !ownMedia.contains(request.coverMediaId()))
			throw new IllegalArgumentException("Ảnh bìa phải là ảnh đã tải lên blog này");
		blog.edit(request.title().strip(), ContentSupport.trimToNull(request.summary()), bodyJson, rendered.html(),
				rendered.readingTimeMin(), request.categoryId(), request.coverMediaId(), visibility);
	}

	/** Slug sinh từ tiêu đề, trùng thì thêm hậu tố số (-2, -3...); bài giữ nguyên slug nếu vẫn khớp gốc mới. */
	private String uniqueSlug(UUID tenantId, String title, Blog self) {
		String base = Slugs.of(title, SLUG_BASE_LENGTH);
		if (base.isEmpty()) base = "blog";
		if (self != null && (self.getSlug().equals(base) || self.getSlug().matches(Pattern.quote(base) + "-\\d+"))) return self.getSlug();
		Set<String> taken = new HashSet<>(blogs.slugsLike(tenantId, base));
		if (!taken.contains(base)) return base;
		for (int n = 2; ; n++) {
			String candidate = base + "-" + n;
			if (!taken.contains(candidate)) return candidate;
		}
	}

	private static String categorySlug(String name) {
		String slug = Slugs.of(name, BlogCategory.MAX_NAME_LENGTH + 20);
		if (slug.isEmpty()) throw new IllegalArgumentException("Tên chuyên mục phải có chữ hoặc số");
		return slug;
	}

	private void snapshot(Blog blog, UUID by) {
		revisions.save(new BlogRevision(blog, revisions.maxVersion(blog.getId()) + 1, by));
	}

	private BlogRevision latestRevision(Blog blog) {
		return revisions.findFirstByBlogIdOrderByVersionNoDesc(blog.getId())
				.orElseThrow(() -> new IllegalStateException("Blog chờ duyệt thiếu revision"));
	}

	private UUID requireReviewer(UUID tenantId) {
		UUID me = access.member(PostPermissions.BLOG_REVIEW, tenantId);
		access.requireCompany(PostPermissions.BLOG_REVIEW, tenantId);
		return me;
	}

	/** Người duyệt không tự duyệt bài mình — muốn bỏ qua duyệt thì cần BLOG_PUBLISH. */
	private Blog lockPending(UUID tenantId, UUID blogId, UUID reviewer) {
		Blog blog = lock(tenantId, blogId);
		if (blog.getStatus() != BlogStatus.PENDING_REVIEW) throw new BusinessConflictException("Bài không ở trạng thái chờ duyệt");
		if (blog.isAuthor(reviewer)) throw new AccessDeniedException("Không được tự duyệt bài của mình");
		return blog;
	}

	/** Không được xem thì 404 như bài không tồn tại, để không lộ bản nháp/bài nhóm khác. */
	private Blog requireReadable(ContentAccess.Viewer viewer, Blog blog) {
		if (!access.canRead(viewer, blog)) throw new NoSuchElementException("Không tìm thấy blog");
		return blog;
	}

	private boolean canSeeHistory(Blog blog, UUID me) {
		return blog.isAuthor(me) || access.hasCompanyGrant(PostPermissions.BLOG_MANAGE, blog.getTenantId())
				|| access.hasCompanyGrant(PostPermissions.BLOG_REVIEW, blog.getTenantId());
	}

	private void requireHistoryAccess(Blog blog, UUID me) {
		if (!canSeeHistory(blog, me)) throw new AccessDeniedException("Chỉ tác giả, người duyệt hoặc quản lý xem được lịch sử blog");
	}

	private void requireOwnerOrManager(Blog blog, UUID me, String ownPermission, String action) {
		if (blog.isAuthor(me)) {
			if (!access.isMember(me, ownPermission, blog.getTenantId())) throw new AccessDeniedException("Thiếu quyền " + action + " blog");
		} else if (!access.hasCompanyGrant(PostPermissions.BLOG_MANAGE, blog.getTenantId())) {
			throw new AccessDeniedException("Chỉ tác giả hoặc người quản lý blog được " + action);
		}
	}

	private static void requireAuthor(Blog blog, UUID me) {
		if (!blog.isAuthor(me)) throw new AccessDeniedException("Chỉ tác giả được thao tác trên blog này");
	}

	private Blog requireBlog(UUID tenantId, UUID blogId) {
		return blogs.findByIdAndTenantIdAndDeletedAtIsNull(blogId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy blog"));
	}

	private Blog lock(UUID tenantId, UUID blogId) {
		return blogs.lockActive(blogId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy blog"));
	}

	private Set<UUID> mediaIds(UUID blogId) {
		return media.findByBlogId(blogId).stream().map(BlogMedia::getId).collect(Collectors.toSet());
	}

	/** Chỉ xoá/thêm phần chênh lệch vì Hibernate flush INSERT trước DELETE (UNIQUE (blog_id, tag_id)). */
	private void syncTags(UUID blogId, List<Tag> wanted) {
		Set<UUID> wantedIds = wanted.stream().map(Tag::getId).collect(Collectors.toSet());
		Set<UUID> kept = new HashSet<>();
		for (BlogTag link : blogTags.findByBlogId(blogId)) {
			if (wantedIds.contains(link.getTagId())) kept.add(link.getTagId());
			else blogTags.delete(link);
		}
		for (UUID tagId : wantedIds) if (!kept.contains(tagId)) blogTags.save(new BlogTag(blogId, tagId));
	}

	private List<Blog> load(List<UUID> ids) {
		Map<UUID, Blog> byId = blogs.findAllById(ids).stream().collect(Collectors.toMap(Blog::getId, Function.identity()));
		return ids.stream().map(byId::get).toList();
	}

	private BlogView view(UUID me, Blog blog, boolean includeReview) {
		blogs.flush();
		Map<UUID, List<TagView>> tagsByBlog = tagsOf(Set.of(blog.getId()));
		CategoryView category = blog.getCategoryId() == null ? null
				: categories.findById(blog.getCategoryId()).map(mapper::toView).orElse(null);
		ReviewView lastReview = !includeReview ? null : reviews.findFirstByBlogIdOrderByCreatedAtDesc(blog.getId())
				.map(r -> mapper.toView(r, authors.of(r.getReviewerId()))).orElse(null);
		List<BlogMediaView> mediaViews = media.findByBlogId(blog.getId()).stream().map(mapper::toView).toList();
		return mapper.toView(blog, authors.of(blog.getAuthorUserId()), json.readTree(blog.getBodyJson()), mediaViews, category,
				tagsByBlog.getOrDefault(blog.getId(), List.of()),
				reactions.summaries(TargetType.BLOG, me, Map.of(blog.getId(), blog.getReactionCount())).get(blog.getId()), lastReview);
	}

	private List<BlogSummaryView> summaries(UUID me, List<Blog> page) {
		if (page.isEmpty()) return List.of();
		Set<UUID> ids = page.stream().map(Blog::getId).collect(Collectors.toSet());
		Map<UUID, List<TagView>> tagsByBlog = tagsOf(ids);
		Set<UUID> categoryIds = page.stream().map(Blog::getCategoryId).filter(Objects::nonNull).collect(Collectors.toSet());
		Map<UUID, CategoryView> categoryViews = categoryIds.isEmpty() ? Map.of() : categories.findByIdIn(categoryIds).stream()
				.collect(Collectors.toMap(BlogCategory::getId, mapper::toView));
		Map<UUID, AuthorView> people = authors.of(page.stream().map(Blog::getAuthorUserId).collect(Collectors.toSet()));
		Map<UUID, Integer> totals = new HashMap<>();
		page.forEach(blog -> totals.put(blog.getId(), blog.getReactionCount()));
		Map<UUID, ReactionSummary> reactionsByBlog = reactions.summaries(TargetType.BLOG, me, totals);
		List<BlogSummaryView> result = new ArrayList<>(page.size());
		for (Blog blog : page) {
			result.add(mapper.toSummary(blog, people.get(blog.getAuthorUserId()),
					blog.getCategoryId() == null ? null : categoryViews.get(blog.getCategoryId()),
					tagsByBlog.getOrDefault(blog.getId(), List.of()), reactionsByBlog.get(blog.getId())));
		}
		return result;
	}

	private Map<UUID, List<TagView>> tagsOf(Set<UUID> blogIds) {
		List<BlogTag> links = blogTags.findByBlogIdIn(blogIds);
		Map<UUID, TagView> tagViews = tags.views(links.stream().map(BlogTag::getTagId).collect(Collectors.toSet()));
		Map<UUID, List<TagView>> result = new HashMap<>();
		for (BlogTag link : links) result.computeIfAbsent(link.getBlogId(), k -> new ArrayList<>()).add(tagViews.get(link.getTagId()));
		result.values().forEach(list -> list.sort(Comparator.comparing(TagView::name)));
		return result;
	}
}
