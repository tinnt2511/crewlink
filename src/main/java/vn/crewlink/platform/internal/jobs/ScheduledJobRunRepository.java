package vn.crewlink.platform.internal.jobs;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

interface ScheduledJobRunRepository extends JpaRepository<ScheduledJobRun, UUID> {

	@Query(value = """
			SELECT * FROM scheduled_job_runs
			WHERE (CAST(:jobKey AS VARCHAR) IS NULL OR job_key = :jobKey)
			AND (CAST(:status AS VARCHAR) IS NULL OR status = :status)
			AND started_at >= :fromTime AND started_at < :toTime
			ORDER BY started_at DESC
			""", countQuery = """
			SELECT count(*) FROM scheduled_job_runs
			WHERE (CAST(:jobKey AS VARCHAR) IS NULL OR job_key = :jobKey)
			AND (CAST(:status AS VARCHAR) IS NULL OR status = :status)
			AND started_at >= :fromTime AND started_at < :toTime
			""", nativeQuery = true)
	Page<ScheduledJobRun> search(@Param("jobKey") String jobKey, @Param("status") String status,
			@Param("fromTime") Instant fromTime, @Param("toTime") Instant toTime, Pageable pageable);

	/** Lần chạy gần nhất của từng job, một truy vấn cho cả danh sách. */
	@Query(value = "SELECT DISTINCT ON (job_key) * FROM scheduled_job_runs ORDER BY job_key, started_at DESC", nativeQuery = true)
	List<ScheduledJobRun> latestPerJob();

	/** Số lần chạy và số lần lỗi từ mốc {@code since}, theo job. Cột: job_key, runs, failures. */
	@Query(value = """
			SELECT job_key AS jobKey, count(*) AS runs, count(*) FILTER (WHERE status IN ('FAILED', 'INTERRUPTED')) AS failures
			FROM scheduled_job_runs WHERE started_at >= :since GROUP BY job_key
			""", nativeQuery = true)
	List<Counts> countsSince(@Param("since") Instant since);

	interface Counts { String getJobKey(); long getRuns(); long getFailures(); }

	/** Lần RUNNING còn sót của máy này sau khi khởi động lại: tiến trình đã chết giữa chừng. */
	@Transactional
	@Modifying
	@Query("UPDATE ScheduledJobRun r SET r.status = 'INTERRUPTED', r.finishedAt = :now, r.errorMessage = 'Ứng dụng dừng giữa chừng' WHERE r.status = 'RUNNING' AND r.node = :node")
	int interruptRunning(@Param("node") String node, @Param("now") Instant now);

	@Transactional
	@Modifying
	@Query("DELETE FROM ScheduledJobRun r WHERE r.startedAt < :cutoff")
	int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
