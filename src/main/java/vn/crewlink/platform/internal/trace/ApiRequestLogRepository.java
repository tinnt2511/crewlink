package vn.crewlink.platform.internal.trace;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ApiRequestLogRepository extends JpaRepository<ApiRequestLog, UUID> {

	// starts_with thay cho LIKE để client không chèn được wildcard '%'/'_' vào bộ lọc path.
	@Query(value = """
			SELECT * FROM api_request_logs
			WHERE (CAST(:traceId AS VARCHAR) IS NULL OR trace_id = :traceId)
			AND (CAST(:userId AS UUID) IS NULL OR user_id = :userId)
			AND (CAST(:method AS VARCHAR) IS NULL OR http_method = :method)
			AND (CAST(:path AS VARCHAR) IS NULL OR starts_with(path, :path))
			AND (CAST(:minStatus AS INTEGER) IS NULL OR status >= :minStatus)
			AND (CAST(:maxStatus AS INTEGER) IS NULL OR status <= :maxStatus)
			AND occurred_at >= :fromTime
			AND occurred_at < :toTime
			ORDER BY occurred_at DESC
			""", countQuery = """
			SELECT count(*) FROM api_request_logs
			WHERE (CAST(:traceId AS VARCHAR) IS NULL OR trace_id = :traceId)
			AND (CAST(:userId AS UUID) IS NULL OR user_id = :userId)
			AND (CAST(:method AS VARCHAR) IS NULL OR http_method = :method)
			AND (CAST(:path AS VARCHAR) IS NULL OR starts_with(path, :path))
			AND (CAST(:minStatus AS INTEGER) IS NULL OR status >= :minStatus)
			AND (CAST(:maxStatus AS INTEGER) IS NULL OR status <= :maxStatus)
			AND occurred_at >= :fromTime
			AND occurred_at < :toTime
			""", nativeQuery = true)
	Page<ApiRequestLog> search(@Param("traceId") String traceId, @Param("userId") UUID userId,
			@Param("method") String method, @Param("path") String path,
			@Param("minStatus") Integer minStatus, @Param("maxStatus") Integer maxStatus,
			@Param("fromTime") Instant fromTime, @Param("toTime") Instant toTime, Pageable pageable);

	@Modifying
	@Query("DELETE FROM ApiRequestLog l WHERE l.occurredAt < :cutoff")
	int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
