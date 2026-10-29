package vn.crewlink.audit.internal;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID> {
	List<AuditEntry> findByTenantIdAndAggregateTypeAndAggregateIdOrderByOccurredAtDesc(
			UUID tenantId, String aggregateType, UUID aggregateId);

	@Query(value = """
			SELECT * FROM audit_entries
			WHERE tenant_id = :tenantId
			AND (:type IS NULL OR aggregate_type = :type)
			AND (:action IS NULL OR action = :action)
			AND (:actor IS NULL OR actor_user_id = :actor)
			AND occurred_at >= :fromTime
			AND occurred_at < :toTime
			ORDER BY occurred_at DESC
			""", countQuery = """
			SELECT count(*) FROM audit_entries
			WHERE tenant_id = :tenantId
			AND (:type IS NULL OR aggregate_type = :type)
			AND (:action IS NULL OR action = :action)
			AND (:actor IS NULL OR actor_user_id = :actor)
			AND occurred_at >= :fromTime
			AND occurred_at < :toTime
			""", nativeQuery = true)
	Page<AuditEntry> search(@Param("tenantId") UUID tenantId, @Param("type") String type,
			@Param("action") String action, @Param("actor") UUID actor,
			@Param("fromTime") Instant fromTime, @Param("toTime") Instant toTime, Pageable pageable);

	@Query(value = """
			SELECT DISTINCT ON (aggregate_id) aggregate_id, count(*) OVER (PARTITION BY aggregate_id) AS change_count,
			       occurred_at AS last_occurred_at, action AS last_action
			FROM audit_entries
			WHERE tenant_id = :tenantId AND aggregate_type = :type
			ORDER BY aggregate_id, occurred_at DESC
			""", nativeQuery = true)
	List<Object[]> summarizeByType(@Param("tenantId") UUID tenantId, @Param("type") String type);
}
