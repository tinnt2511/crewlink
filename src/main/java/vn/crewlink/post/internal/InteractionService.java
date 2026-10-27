package vn.crewlink.post.internal;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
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
import vn.crewlink.post.PostPermissions;

/** Đích tương tác đã được PostService/BlogService kiểm quyền xem và trạng thái. */
record InteractionTarget(TargetType type, UUID tenantId, UUID id, ContentAccess.Viewer viewer) {}

/**
 * Bình luận và cảm xúc dùng chung cho post và blog qua (targetType, targetId) — ADR-006. Vì cùng module nên counter
 * comment_count/reaction_count cập nhật đồng bộ trong cùng transaction bằng UPDATE nguyên tử, thay vì qua domain
 * event như ADR dự kiến cho trường hợp Comments/Reactions là module riêng.
 */
@Service
class InteractionService {
	static final int MAX_COMMENT_PAGE_SIZE = 100;
	static final int MAX_REACTOR_PAGE_SIZE = 100;

	private final PostService posts;
	private final BlogService blogs;
	private final PostRepository postRows;
	private final BlogRepository blogRows;
	private final ContentCommentRepository comments;
	private final ContentReactionRepository reactions;
	private final ContentQueries queries;
	private final ReactionStats stats;
	private final Authors authors;
	private final ContentMapper mapper;
	private final ContentAccess access;
	private final AuditTrail audit;
	InteractionService(PostService posts, BlogService blogs, PostRepository postRows, BlogRepository blogRows,
			ContentCommentRepository comments, ContentReactionRepository reactions, ContentQueries queries, ReactionStats stats,
			Authors authors, ContentMapper mapper, ContentAccess access, AuditTrail audit) {
		this.posts = posts; this.blogs = blogs; this.postRows = postRows; this.blogRows = blogRows; this.comments = comments;
		this.reactions = reactions; this.queries = queries; this.stats = stats; this.authors = authors; this.mapper = mapper;
		this.access = access; this.audit = audit;
	}

	@Transactional(readOnly = true)
	CommentPage comments(TargetType type, UUID tenantId, UUID targetId, UUID afterId, Integer limit) {
		InteractionTarget target = target(type, tenantId, targetId, false);
		int size = ContentSupport.pageSize(limit, MAX_COMMENT_PAGE_SIZE);
		List<ContentComment> rows;
		if (afterId == null) {
			rows = comments.findFirst(type.name(), target.id(), size + 1);
		} else {
			comments.findById(afterId).filter(c -> c.getTargetType() == type && c.getTargetId().equals(target.id()))
					.orElseThrow(() -> new IllegalArgumentException("Tham số after không hợp lệ"));
			rows = comments.findAfter(type.name(), target.id(), afterId, size + 1);
		}
		boolean hasMore = rows.size() > size;
		List<ContentComment> page = hasMore ? rows.subList(0, size) : rows;
		Map<UUID, AuthorView> people = authors.of(page.stream().map(ContentComment::getAuthorUserId).collect(Collectors.toSet()));
		return new CommentPage(page.stream().map(c -> mapper.toView(c, people.get(c.getAuthorUserId()))).toList(),
				hasMore ? page.get(page.size() - 1).getId() : null);
	}

	@Transactional
	CommentView comment(TargetType type, UUID tenantId, UUID targetId, CommentRequest request) {
		InteractionTarget target = interact(type, tenantId, targetId);
		UUID me = target.viewer().userId();
		ContentComment comment = comments.saveAndFlush(new ContentComment(tenantId, type, target.id(), me, request.content().strip()));
		addComments(target, 1);
		return mapper.toView(comment, authors.of(me));
	}

	/** Chỉ người viết sửa bình luận; người kiểm duyệt chỉ gỡ. */
	@Transactional
	CommentView editComment(TargetType type, UUID tenantId, UUID targetId, UUID commentId, CommentRequest request) {
		InteractionTarget target = interact(type, tenantId, targetId);
		UUID me = target.viewer().userId();
		ContentComment comment = requireComment(target, commentId);
		if (!comment.isAuthor(me)) throw new AccessDeniedException("Chỉ người viết được sửa bình luận");
		comment.edit(request.content().strip(), ContentSupport.now());
		comments.flush();
		return mapper.toView(comment, authors.of(me));
	}

	/** Người viết, hoặc người kiểm duyệt của loại nội dung đó (POST_MODERATE / BLOG_MANAGE), gỡ được bình luận. */
	@Transactional
	void deleteComment(TargetType type, UUID tenantId, UUID targetId, UUID commentId) {
		InteractionTarget target = target(type, tenantId, targetId, false);
		UUID me = target.viewer().userId();
		ContentComment comment = requireComment(target, commentId);
		if (comment.isAuthor(me)) {
			if (!access.isMember(me, PostPermissions.CONTENT_INTERACT, tenantId)) throw new AccessDeniedException("Thiếu quyền tương tác");
		} else if (!target.viewer().moderator()) {
			throw new AccessDeniedException("Chỉ người viết hoặc người kiểm duyệt được xoá bình luận");
		}
		comment.delete(me, ContentSupport.now());
		addComments(target, -1);
		audit.record(tenantId, AuditEntityTypes.CONTENT_COMMENT, comment.getId(), AuditActions.DELETED, Set.of("deletedAt"));
	}

	/** Mỗi người một cảm xúc/nội dung: bấm loại khác thì đổi loại, bấm lại cùng loại không lỗi (client gửi lại được). */
	@Transactional
	ReactionSummary react(TargetType type, UUID tenantId, UUID targetId, ReactionType reactionType) {
		InteractionTarget target = interact(type, tenantId, targetId);
		UUID me = target.viewer().userId();
		Optional<ContentReaction> existing = reactions.findByTargetTypeAndTargetIdAndUserId(type, target.id(), me);
		if (existing.isPresent()) {
			existing.get().change(reactionType);
		} else {
			reactions.save(new ContentReaction(tenantId, type, target.id(), me, reactionType));
			addReactions(target, 1);
		}
		reactions.flush();
		return stats.fresh(type, me, target.id());
	}

	@Transactional
	ReactionSummary unreact(TargetType type, UUID tenantId, UUID targetId) {
		InteractionTarget target = interact(type, tenantId, targetId);
		UUID me = target.viewer().userId();
		reactions.findByTargetTypeAndTargetIdAndUserId(type, target.id(), me).ifPresent(reaction -> {
			reactions.delete(reaction);
			addReactions(target, -1);
		});
		reactions.flush();
		return stats.fresh(type, me, target.id());
	}

	@Transactional(readOnly = true)
	ReactorPage reactors(TargetType type, UUID tenantId, UUID targetId, ReactionType filter, UUID beforeId, Integer limit) {
		InteractionTarget target = target(type, tenantId, targetId, false);
		int size = ContentSupport.pageSize(limit, MAX_REACTOR_PAGE_SIZE);
		if (beforeId != null) {
			reactions.findById(beforeId).filter(r -> r.getTargetId().equals(target.id()))
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
		}
		List<UUID> ids = queries.reactions(type, target.id(), filter, beforeId, size + 1);
		boolean hasMore = ids.size() > size;
		List<UUID> pageIds = hasMore ? ids.subList(0, size) : ids;
		Map<UUID, ContentReaction> byId = reactions.findAllById(pageIds).stream()
				.collect(Collectors.toMap(ContentReaction::getId, Function.identity()));
		List<ContentReaction> page = pageIds.stream().map(byId::get).toList();
		Map<UUID, AuthorView> people = authors.of(page.stream().map(ContentReaction::getUserId).collect(Collectors.toSet()));
		return new ReactorPage(page.stream().map(r -> mapper.toView(r, people.get(r.getUserId()))).toList(),
				hasMore ? pageIds.get(pageIds.size() - 1) : null);
	}

	private InteractionTarget interact(TargetType type, UUID tenantId, UUID targetId) {
		InteractionTarget target = target(type, tenantId, targetId, true);
		if (!access.isMember(target.viewer().userId(), PostPermissions.CONTENT_INTERACT, tenantId))
			throw new AccessDeniedException("Thiếu quyền tương tác");
		return target;
	}

	/**
	 * Viewer.moderator ở đây là người kiểm duyệt của đúng loại nội dung: POST_MODERATE cho post, BLOG_MANAGE cho
	 * blog — đó cũng là người được gỡ bình luận của người khác.
	 */
	private InteractionTarget target(TargetType type, UUID tenantId, UUID targetId, boolean write) {
		return switch (type) {
			case POST -> posts.target(tenantId, targetId, write);
			case BLOG -> blogs.target(tenantId, targetId, write);
		};
	}

	private ContentComment requireComment(InteractionTarget target, UUID commentId) {
		return comments.findByIdAndTargetTypeAndTargetIdAndDeletedAtIsNull(commentId, target.type(), target.id())
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy bình luận"));
	}

	private void addComments(InteractionTarget target, int delta) {
		switch (target.type()) {
			case POST -> postRows.addComments(target.id(), delta);
			case BLOG -> blogRows.addComments(target.id(), delta);
		}
	}

	private void addReactions(InteractionTarget target, int delta) {
		switch (target.type()) {
			case POST -> postRows.addReactions(target.id(), delta);
			case BLOG -> blogRows.addReactions(target.id(), delta);
		}
	}
}
