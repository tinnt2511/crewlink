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

interface BlogRepository extends JpaRepository<Blog, UUID> {
	Optional<Blog> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);
	Optional<Blog> findByTenantIdAndSlugAndDeletedAtIsNull(UUID tenantId, String slug);
	/** Khoá dòng blog khi chuyển trạng thái để hai người duyệt cùng lúc không cùng ghi kết quả. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT b FROM Blog b WHERE b.id = :id AND b.tenantId = :tenantId AND b.deletedAt IS NULL")
	Optional<Blog> lockActive(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

	/** Slug đã dùng (kể cả bài đã xoá, vì UNIQUE ở DB vẫn tính) có cùng gốc, để chọn hậu tố số kế tiếp. */
	@Query("SELECT b.slug FROM Blog b WHERE b.tenantId = :tenantId AND (b.slug = :base OR b.slug LIKE CONCAT(:base, '-%'))")
	List<String> slugsLike(@Param("tenantId") UUID tenantId, @Param("base") String base);

	@Modifying
	@Query("UPDATE Blog b SET b.viewCount = b.viewCount + 1 WHERE b.id = :id")
	int addView(@Param("id") UUID id);

	@Modifying
	@Query("UPDATE Blog b SET b.commentCount = b.commentCount + :delta WHERE b.id = :id")
	int addComments(@Param("id") UUID id, @Param("delta") int delta);

	@Modifying
	@Query("UPDATE Blog b SET b.reactionCount = b.reactionCount + :delta WHERE b.id = :id")
	int addReactions(@Param("id") UUID id, @Param("delta") int delta);
}
interface BlogMediaRepository extends JpaRepository<BlogMedia, UUID> {
	Optional<BlogMedia> findByIdAndBlogId(UUID id, UUID blogId);
	List<BlogMedia> findByBlogId(UUID blogId);
	long countByBlogId(UUID blogId);
}
interface BlogTagRepository extends JpaRepository<BlogTag, UUID> {
	List<BlogTag> findByBlogIdIn(Collection<UUID> blogIds);
	List<BlogTag> findByBlogId(UUID blogId);
}
interface BlogRevisionRepository extends JpaRepository<BlogRevision, UUID> {
	List<BlogRevision> findByBlogIdOrderByVersionNoDesc(UUID blogId);
	Optional<BlogRevision> findFirstByBlogIdOrderByVersionNoDesc(UUID blogId);
	@Query("SELECT COALESCE(MAX(r.versionNo), 0) FROM BlogRevision r WHERE r.blogId = :blogId")
	int maxVersion(@Param("blogId") UUID blogId);
}
interface BlogReviewRepository extends JpaRepository<BlogReview, UUID> {
	List<BlogReview> findByBlogIdOrderByCreatedAtDesc(UUID blogId);
	Optional<BlogReview> findFirstByBlogIdOrderByCreatedAtDesc(UUID blogId);
}
interface BlogCategoryRepository extends JpaRepository<BlogCategory, UUID> {
	Optional<BlogCategory> findByIdAndTenantId(UUID id, UUID tenantId);
	List<BlogCategory> findByTenantIdOrderBySortOrderAscNameAsc(UUID tenantId);
	List<BlogCategory> findByIdIn(Collection<UUID> ids);
	boolean existsByTenantIdAndSlugAndIdNot(UUID tenantId, String slug, UUID id);
	boolean existsByTenantIdAndSlug(UUID tenantId, String slug);
}
