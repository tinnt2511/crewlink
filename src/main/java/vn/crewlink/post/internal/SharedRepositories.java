package vn.crewlink.post.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TagRepository extends JpaRepository<Tag, UUID> {
	List<Tag> findByTenantIdAndSlugIn(UUID tenantId, Collection<String> slugs);
	Optional<Tag> findByTenantIdAndSlug(UUID tenantId, String slug);
	List<Tag> findByIdIn(Collection<UUID> ids);
	@Query(value = """
			SELECT * FROM tags
			WHERE tenant_id = :tenantId AND slug LIKE CONCAT(:prefix, '%')
			ORDER BY slug
			LIMIT :limit
			""", nativeQuery = true)
	List<Tag> search(@Param("tenantId") UUID tenantId, @Param("prefix") String prefix, @Param("limit") int limit);
}

interface ContentCommentRepository extends JpaRepository<ContentComment, UUID> {
	Optional<ContentComment> findByIdAndTargetTypeAndTargetIdAndDeletedAtIsNull(UUID id, TargetType targetType, UUID targetId);

	/** Bình luận đọc từ cũ đến mới như một cuộc trò chuyện dưới bài. */
	@Query(value = """
			SELECT * FROM content_comments
			WHERE target_type = :targetType AND target_id = :targetId AND deleted_at IS NULL
			ORDER BY created_at, id
			LIMIT :limit
			""", nativeQuery = true)
	List<ContentComment> findFirst(@Param("targetType") String targetType, @Param("targetId") UUID targetId, @Param("limit") int limit);

	@Query(value = """
			SELECT * FROM content_comments
			WHERE target_type = :targetType AND target_id = :targetId AND deleted_at IS NULL
			  AND (created_at, id) > (SELECT c.created_at, c.id FROM content_comments c WHERE c.id = :afterId)
			ORDER BY created_at, id
			LIMIT :limit
			""", nativeQuery = true)
	List<ContentComment> findAfter(@Param("targetType") String targetType, @Param("targetId") UUID targetId,
			@Param("afterId") UUID afterId, @Param("limit") int limit);
}

interface ContentReactionRepository extends JpaRepository<ContentReaction, UUID> {
	Optional<ContentReaction> findByTargetTypeAndTargetIdAndUserId(TargetType targetType, UUID targetId, UUID userId);

	@Query("SELECT r.targetId, r.reactionType, COUNT(r) FROM ContentReaction r WHERE r.targetType = :targetType "
			+ "AND r.targetId IN :targetIds GROUP BY r.targetId, r.reactionType")
	List<Object[]> countByType(@Param("targetType") TargetType targetType, @Param("targetIds") Collection<UUID> targetIds);

	@Query("SELECT r FROM ContentReaction r WHERE r.targetType = :targetType AND r.userId = :userId AND r.targetId IN :targetIds")
	List<ContentReaction> mine(@Param("targetType") TargetType targetType, @Param("userId") UUID userId,
			@Param("targetIds") Collection<UUID> targetIds);
}
