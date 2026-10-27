package vn.crewlink.post.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PostRepository extends JpaRepository<Post, UUID> {
	Optional<Post> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);
	/** Khoá dòng bài khi thêm tệp để hai lượt tải song song không vượt giới hạn số tệp. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Post p WHERE p.id = :id AND p.tenantId = :tenantId AND p.deletedAt IS NULL")
	Optional<Post> lockActive(@Param("id") UUID id, @Param("tenantId") UUID tenantId);
	long countByTenantIdAndPinnedAtIsNotNullAndDeletedAtIsNull(UUID tenantId);

	/** UPDATE nguyên tử để hai bình luận song song không ghi đè counter của nhau. */
	@Modifying
	@Query("UPDATE Post p SET p.commentCount = p.commentCount + :delta WHERE p.id = :id")
	int addComments(@Param("id") UUID id, @Param("delta") int delta);

	@Modifying
	@Query("UPDATE Post p SET p.reactionCount = p.reactionCount + :delta WHERE p.id = :id")
	int addReactions(@Param("id") UUID id, @Param("delta") int delta);
}
interface PostMediaRepository extends JpaRepository<PostMedia, UUID> {
	List<PostMedia> findByPostIdInOrderBySortOrderAsc(Collection<UUID> postIds);
	Optional<PostMedia> findByIdAndPostId(UUID id, UUID postId);
	long countByPostId(UUID postId);
	@Query("SELECT COALESCE(MAX(m.sortOrder), 0) FROM PostMedia m WHERE m.postId = :postId")
	int maxSortOrder(@Param("postId") UUID postId);
}
interface PostMentionRepository extends JpaRepository<PostMention, UUID> {
	List<PostMention> findByPostIdIn(Collection<UUID> postIds);
	List<PostMention> findByPostId(UUID postId);
}
interface PostTagRepository extends JpaRepository<PostTag, UUID> {
	List<PostTag> findByPostIdIn(Collection<UUID> postIds);
	List<PostTag> findByPostId(UUID postId);
}
