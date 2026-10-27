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
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.post.PostPermissions;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;

@Service
class PostService {
	static final int MAX_FEED_PAGE_SIZE = 50;
	/** Giới hạn bài ghim để đầu bảng tin không bị ghim tràn, đẩy bài mới xuống khỏi màn hình. */
	static final int MAX_PINNED = 5;
	static final Duration FILE_LINK_TTL = Duration.ofMinutes(10);

	private final PostRepository posts;
	private final PostMediaRepository media;
	private final PostMentionRepository mentions;
	private final PostTagRepository postTags;
	private final ContentQueries queries;
	private final TagService tags;
	private final ReactionStats reactions;
	private final Authors authors;
	private final ContentMapper mapper;
	private final ContentAccess access;
	private final UserDirectory users;
	private final StorageService storage;
	private final AuditTrail audit;
	PostService(PostRepository posts, PostMediaRepository media, PostMentionRepository mentions, PostTagRepository postTags,
			ContentQueries queries, TagService tags, ReactionStats reactions, Authors authors, ContentMapper mapper,
			ContentAccess access, UserDirectory users, StorageService storage, AuditTrail audit) {
		this.posts = posts; this.media = media; this.mentions = mentions; this.postTags = postTags; this.queries = queries;
		this.tags = tags; this.reactions = reactions; this.authors = authors; this.mapper = mapper; this.access = access;
		this.users = users; this.storage = storage; this.audit = audit;
	}

	/** {@code authorId} phục vụ trang cá nhân (ERD index posts(author_id, created_at)); {@code tag} nhận tên hoặc slug. */
	@Transactional(readOnly = true)
	PostPage feed(UUID tenantId, UUID beforeId, Integer limit, UUID groupId, UUID authorId, String tag) {
		var viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		int size = ContentSupport.pageSize(limit, MAX_FEED_PAGE_SIZE);
		if (beforeId != null) {
			// Bài đã gỡ vẫn làm mốc được, kẻo người đang cuộn bị lỗi chỉ vì bài cuối trang vừa bị gỡ.
			posts.findById(beforeId).filter(p -> p.getTenantId().equals(tenantId))
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
		}
		var filter = new ContentQueries.PostFilter(groupId, authorId, TagService.filterSlug(tag), beforeId, false);
		List<UUID> ids = queries.posts(tenantId, viewer, filter, size + 1);
		boolean hasMore = ids.size() > size;
		List<Post> page = load(hasMore ? ids.subList(0, size) : ids);
		return new PostPage(views(viewer.userId(), page), hasMore ? page.get(page.size() - 1).getId() : null);
	}

	/** Bài ghim trả riêng, mới ghim lên trước; bảng tin chính vẫn giữ thứ tự thời gian và vẫn chứa bài ghim. */
	@Transactional(readOnly = true)
	List<PostView> pinned(UUID tenantId) {
		var viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		var filter = new ContentQueries.PostFilter(null, null, null, null, true);
		return views(viewer.userId(), load(queries.posts(tenantId, viewer, filter, MAX_PINNED)));
	}

	@Transactional(readOnly = true)
	PostView get(UUID tenantId, UUID postId) {
		var viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		return view(viewer.userId(), requireVisible(viewer, tenantId, postId));
	}

	@Transactional
	PostView create(UUID tenantId, PostRequest request) {
		var viewer = access.viewer(PostPermissions.POST_CREATE, PostPermissions.POST_MODERATE, tenantId);
		Visibility visibility = request.visibility() == null ? Visibility.COMPANY : request.visibility();
		access.validateTarget(tenantId, visibility, request.groupId(), viewer);
		String content = request.content().strip();
		Set<UUID> mentioned = mentionsOf(tenantId, content);
		Post post = posts.saveAndFlush(new Post(tenantId, viewer.userId(), content, visibility, request.groupId()));
		syncTags(post.getId(), tags.resolve(tenantId, request.tags()));
		syncMentions(post.getId(), mentioned);
		audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.CREATED, Set.of("content", "visibility", "groupId", "tags"));
		return view(viewer.userId(), post);
	}

	/** Chỉ tác giả sửa nội dung; người kiểm duyệt chỉ ẩn/gỡ bài, không sửa lời của người khác. */
	@Transactional
	PostView update(UUID tenantId, UUID postId, PostRequest request) {
		var viewer = access.viewer(PostPermissions.POST_UPDATE_OWN, PostPermissions.POST_MODERATE, tenantId);
		Post post = requireVisible(viewer, tenantId, postId);
		requireAuthor(post, viewer.userId());
		Visibility visibility = request.visibility() == null ? Visibility.COMPANY : request.visibility();
		access.validateTarget(tenantId, visibility, request.groupId(), viewer);
		String content = request.content().strip();
		Set<UUID> mentioned = mentionsOf(tenantId, content);
		post.edit(content, visibility, request.groupId(), ContentSupport.now());
		syncTags(post.getId(), tags.resolve(tenantId, request.tags()));
		syncMentions(post.getId(), mentioned);
		audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.UPDATED, Set.of("content", "visibility", "groupId", "tags"));
		return view(viewer.userId(), post);
	}

	/** Tác giả gỡ bài mình cần POST_DELETE_OWN; gỡ bài người khác cần POST_MODERATE phạm vi công ty. */
	@Transactional
	void delete(UUID tenantId, UUID postId) {
		UUID me = access.requireCurrentUser();
		Post post = requirePost(tenantId, postId);
		if (post.isAuthor(me)) {
			if (!access.isMember(me, PostPermissions.POST_DELETE_OWN, tenantId)) throw new AccessDeniedException("Thiếu quyền gỡ bài");
		} else if (!access.hasCompanyGrant(PostPermissions.POST_MODERATE, tenantId)) {
			throw new AccessDeniedException("Chỉ tác giả hoặc người kiểm duyệt được gỡ bài");
		}
		post.delete(me, ContentSupport.now());
		audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.DELETED, Set.of("deletedAt"));
	}

	/** Ảnh hoặc tệp văn phòng ≤ 10 MB, tối đa 10 tệp/bài (ADR-007); chỉ tác giả. */
	@Transactional
	PostMediaView addMedia(UUID tenantId, UUID postId, String fileName, InputStream data, long declaredSize) {
		UUID me = access.member(PostPermissions.POST_UPDATE_OWN, tenantId);
		Post post = posts.lockActive(postId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết"));
		requireAuthor(post, me);
		if (media.countByPostId(postId) >= PostMedia.MAX_PER_POST)
			throw new BusinessConflictException("Mỗi bài tối đa " + PostMedia.MAX_PER_POST + " tệp");
		byte[] bytes = ContentFiles.read(data, declaredSize);
		ContentFiles.Accepted accepted = ContentFiles.accept(fileName, bytes, true);
		StoredFileResponse stored = storage.storeForRecord(tenantId, accepted.displayName(), accepted.contentType(),
				new ByteArrayInputStream(bytes), accepted.kind() == MediaKind.IMAGE ? FileCategory.MEDIA_IMAGE : FileCategory.DOCUMENT,
				PostFilePolicy.MODULE, post.getId(), me);
		PostMedia saved = media.save(new PostMedia(post.getId(), stored.id(), accepted.kind(), media.maxSortOrder(postId) + 1,
				accepted.displayName(), stored.contentType(), stored.sizeBytes()));
		return mapper.toView(saved);
	}

	/**
	 * Gỡ tệp khỏi bài: tệp vẫn nằm trong storage vì storage không cho xoá tệp đã gắn hồ sơ, nhưng không còn API nào
	 * cấp link mới cho tệp đã gỡ (view không lộ fileId).
	 */
	@Transactional
	void removeMedia(UUID tenantId, UUID postId, UUID mediaId) {
		UUID me = access.member(PostPermissions.POST_UPDATE_OWN, tenantId);
		Post post = requirePost(tenantId, postId);
		requireAuthor(post, me);
		media.delete(media.findByIdAndPostId(mediaId, postId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tệp trong bài")));
	}

	@Transactional(readOnly = true)
	FileLink mediaLink(UUID tenantId, UUID postId, UUID mediaId) {
		var viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		requireVisible(viewer, tenantId, postId);
		PostMedia item = media.findByIdAndPostId(mediaId, postId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tệp trong bài"));
		// Tính hạn trước khi ký để hạn báo cho client không muộn hơn hạn thật của chữ ký.
		Instant expiresAt = Instant.now().plus(FILE_LINK_TTL);
		String url = storage.generateSignedUrl(item.getFileId(), FILE_LINK_TTL);
		return new FileLink(url, expiresAt, item.getFileName(), item.getContentType(), item.getSizeBytes());
	}

	@Transactional
	PostView pin(UUID tenantId, UUID postId) {
		UUID me = access.member(PostPermissions.POST_READ, tenantId);
		access.requireCompany(PostPermissions.POST_MODERATE, tenantId);
		Post post = requirePost(tenantId, postId);
		if (!post.isPublished()) throw new BusinessConflictException("Bài đang bị ẩn, không ghim được");
		if (post.getPinnedAt() == null) {
			if (posts.countByTenantIdAndPinnedAtIsNotNullAndDeletedAtIsNull(tenantId) >= MAX_PINNED)
				throw new BusinessConflictException("Chỉ ghim tối đa " + MAX_PINNED + " bài, hãy bỏ ghim bớt");
			post.pin(me, ContentSupport.now());
			audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.PINNED, Set.of("pinnedAt"));
		}
		return view(me, post);
	}

	@Transactional
	PostView unpin(UUID tenantId, UUID postId) {
		UUID me = access.member(PostPermissions.POST_READ, tenantId);
		access.requireCompany(PostPermissions.POST_MODERATE, tenantId);
		Post post = requirePost(tenantId, postId);
		if (post.getPinnedAt() != null) {
			post.unpin();
			audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.UNPINNED, Set.of("pinnedAt"));
		}
		return view(me, post);
	}

	/** ADR-004: Post không duyệt trước, vi phạm thì moderator ẩn; ẩn lặp lại giữ lý do và thời điểm cũ. */
	@Transactional
	PostView hide(UUID tenantId, UUID postId, HideRequest request) {
		UUID me = access.member(PostPermissions.POST_READ, tenantId);
		access.requireCompany(PostPermissions.POST_MODERATE, tenantId);
		Post post = requirePost(tenantId, postId);
		if (post.isPublished()) {
			post.hide(me, request.reason().strip(), ContentSupport.now());
			audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.HIDDEN, Set.of("status", "hiddenReason"));
		}
		return view(me, post);
	}

	@Transactional
	PostView unhide(UUID tenantId, UUID postId) {
		UUID me = access.member(PostPermissions.POST_READ, tenantId);
		access.requireCompany(PostPermissions.POST_MODERATE, tenantId);
		Post post = requirePost(tenantId, postId);
		if (!post.isPublished()) {
			post.unhide();
			audit.record(tenantId, AuditEntityTypes.POST, post.getId(), AuditActions.UNHIDDEN, Set.of("status"));
		}
		return view(me, post);
	}

	/** Tag dùng chung post/blog nên người chỉ có BLOG_READ cũng gợi ý được. */
	@Transactional(readOnly = true)
	List<TagView> searchTags(UUID tenantId, String query, Integer limit) {
		UUID me = access.requireCurrentUser();
		if (!access.isMember(me, PostPermissions.POST_READ, tenantId) && !access.isMember(me, PostPermissions.BLOG_READ, tenantId))
			throw new AccessDeniedException("Không thuộc công ty của bảng tin");
		return tags.search(tenantId, query, limit);
	}

	/** Đích bình luận/cảm xúc: phải xem được bài; bài đang bị ẩn vẫn đọc được bình luận nhưng không thêm mới. */
	@Transactional(readOnly = true)
	InteractionTarget target(UUID tenantId, UUID postId, boolean write) {
		var viewer = access.viewer(PostPermissions.POST_READ, PostPermissions.POST_MODERATE, tenantId);
		Post post = requireVisible(viewer, tenantId, postId);
		if (write && !post.isPublished()) throw new BusinessConflictException("Bài đang bị ẩn, không tương tác được");
		return new InteractionTarget(TargetType.POST, tenantId, postId, viewer);
	}

	/**
	 * Không lộ sự tồn tại của bài nhóm khác/bài riêng tư/bài bị ẩn: người không được xem nhận 404 như bài không có.
	 */
	private Post requireVisible(ContentAccess.Viewer viewer, UUID tenantId, UUID postId) {
		Post post = requirePost(tenantId, postId);
		if (!access.canRead(viewer, post)) throw new NoSuchElementException("Không tìm thấy bài viết");
		return post;
	}

	private Post requirePost(UUID tenantId, UUID postId) {
		return posts.findByIdAndTenantIdAndDeletedAtIsNull(postId, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết"));
	}

	private static void requireAuthor(Post post, UUID me) {
		if (!post.isAuthor(me)) throw new AccessDeniedException("Chỉ tác giả được sửa bài viết");
	}

	/** Chỉ nhắc được người đang hoạt động của cùng công ty, để mention không thành kênh dò tài khoản công ty khác. */
	private Set<UUID> mentionsOf(UUID tenantId, String content) {
		Set<UUID> ids = Mentions.parse(content);
		if (ids.isEmpty()) return ids;
		var profiles = users.profiles(ids);
		for (UUID id : ids) {
			var profile = profiles.get(id);
			if (profile == null || !profile.active() || !tenantId.equals(profile.tenantId()))
				throw new IllegalArgumentException("Người được nhắc không thuộc công ty: " + id);
		}
		return ids;
	}

	/**
	 * Chỉ xoá/thêm phần chênh lệch: Hibernate flush INSERT trước DELETE, nên xoá hết rồi thêm lại cùng tag sẽ vấp
	 * UNIQUE (post_id, tag_id).
	 */
	private void syncTags(UUID postId, List<Tag> wanted) {
		Set<UUID> wantedIds = wanted.stream().map(Tag::getId).collect(Collectors.toSet());
		List<PostTag> current = postTags.findByPostId(postId);
		Set<UUID> currentIds = new HashSet<>();
		for (PostTag link : current) {
			if (wantedIds.contains(link.getTagId())) currentIds.add(link.getTagId());
			else postTags.delete(link);
		}
		for (UUID tagId : wantedIds) if (!currentIds.contains(tagId)) postTags.save(new PostTag(postId, tagId));
	}

	private void syncMentions(UUID postId, Set<UUID> wanted) {
		List<PostMention> current = mentions.findByPostId(postId);
		Set<UUID> kept = new HashSet<>();
		for (PostMention mention : current) {
			if (wanted.contains(mention.getMentionedUserId())) kept.add(mention.getMentionedUserId());
			else mentions.delete(mention);
		}
		for (UUID userId : wanted) if (!kept.contains(userId)) mentions.save(new PostMention(postId, userId));
	}

	private List<Post> load(List<UUID> ids) {
		Map<UUID, Post> byId = posts.findAllById(ids).stream().collect(Collectors.toMap(Post::getId, Function.identity()));
		return ids.stream().map(byId::get).toList();
	}

	private PostView view(UUID me, Post post) {
		return views(me, List.of(post)).get(0);
	}

	/** Gom truy vấn theo cả trang (tệp, tag, mention, cảm xúc, tác giả) thay vì từng bài một. */
	private List<PostView> views(UUID me, List<Post> page) {
		if (page.isEmpty()) return List.of();
		Set<UUID> ids = page.stream().map(Post::getId).collect(Collectors.toSet());
		Map<UUID, List<PostMediaView>> mediaByPost = media.findByPostIdInOrderBySortOrderAsc(ids).stream()
				.collect(Collectors.groupingBy(PostMedia::getPostId, Collectors.mapping(mapper::toView, Collectors.toList())));
		List<PostTag> tagLinks = postTags.findByPostIdIn(ids);
		Map<UUID, TagView> tagViews = tags.views(tagLinks.stream().map(PostTag::getTagId).collect(Collectors.toSet()));
		Map<UUID, List<TagView>> tagsByPost = tagLinks.stream().collect(Collectors.groupingBy(PostTag::getPostId,
				Collectors.mapping(link -> tagViews.get(link.getTagId()), Collectors.toList())));
		List<PostMention> mentionLinks = mentions.findByPostIdIn(ids);
		Set<UUID> people = new HashSet<>();
		page.forEach(post -> people.add(post.getAuthorUserId()));
		mentionLinks.forEach(mention -> people.add(mention.getMentionedUserId()));
		Map<UUID, AuthorView> profiles = authors.of(people);
		Map<UUID, List<AuthorView>> mentionsByPost = mentionLinks.stream().collect(Collectors.groupingBy(PostMention::getPostId,
				Collectors.mapping(mention -> profiles.get(mention.getMentionedUserId()), Collectors.toList())));
		Map<UUID, Integer> totals = new HashMap<>();
		page.forEach(post -> totals.put(post.getId(), post.getReactionCount()));
		Map<UUID, ReactionSummary> reactionsByPost = reactions.summaries(TargetType.POST, me, totals);
		List<PostView> result = new ArrayList<>(page.size());
		for (Post post : page) {
			List<TagView> postTagViews = new ArrayList<>(tagsByPost.getOrDefault(post.getId(), List.of()));
			postTagViews.sort(Comparator.comparing(TagView::name));
			result.add(mapper.toView(post, profiles.get(post.getAuthorUserId()), postTagViews,
					mentionsByPost.getOrDefault(post.getId(), List.of()), mediaByPost.getOrDefault(post.getId(), List.of()),
					reactionsByPost.get(post.getId())));
		}
		return result;
	}
}
