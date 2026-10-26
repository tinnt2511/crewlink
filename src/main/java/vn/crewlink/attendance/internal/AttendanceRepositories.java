package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ShiftPatternRepository extends JpaRepository<ShiftPattern, UUID> {
	Optional<ShiftPattern> findByIdAndTenantId(UUID id, UUID tenantId);
	List<ShiftPattern> findByTenantIdOrderByCode(UUID tenantId);
}
interface ShiftScheduleRepository extends JpaRepository<ShiftSchedule, UUID> {
	List<ShiftSchedule> findByTenantIdAndWorkDateBetween(UUID tenantId, LocalDate from, LocalDate to);
	boolean existsByEmployeeIdAndWorkDate(UUID employeeId, LocalDate workDate);
	List<ShiftSchedule> findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(
			UUID tenantId, UUID employeeId, LocalDate from, LocalDate to);
}
interface AttendancePunchRepository extends JpaRepository<AttendancePunch, UUID> {
	/** Mọi truy vấn tính công loại log đã bị hủy (bản ghi hủy nằm riêng, log gốc không bị sửa). */
	@Query("select p from AttendancePunch p where p.tenantId = :tenantId and p.employeeId = :employeeId and p.occurredAt >= :from "
			+ "and p.occurredAt < :to and not exists (select 1 from PunchVoid v where v.punchId = p.id) order by p.occurredAt")
	List<AttendancePunch> findByTenantIdAndEmployeeIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
			@Param("tenantId") UUID tenantId, @Param("employeeId") UUID employeeId, @Param("from") Instant from, @Param("to") Instant to);
	Optional<AttendancePunch> findByIdAndTenantId(UUID id, UUID tenantId);
	/** Log có thiết bị hoặc kiosk, chưa bị hủy, để đối soát đồ thị chống chấm hộ. */
	@Query("select p from AttendancePunch p where p.tenantId = :tenantId and p.occurredAt >= :since and (p.deviceId is not null or p.kioskId is not null) "
			+ "and not exists (select 1 from PunchVoid v where v.punchId = p.id)")
	List<AttendancePunch> findWithDeviceSince(@Param("tenantId") UUID tenantId, @Param("since") Instant since);
	Optional<AttendancePunch> findByTenantIdAndSourceAndExternalEventId(UUID tenantId, String source, String externalEventId);
	@Query("select p from AttendancePunch p where p.tenantId = :tenantId and p.occurredAt >= :from and p.occurredAt < :to "
			+ "and not exists (select 1 from PunchVoid v where v.punchId = p.id) order by p.occurredAt")
	List<AttendancePunch> findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
			@Param("tenantId") UUID tenantId, @Param("from") Instant from, @Param("to") Instant to);
}
interface AttendanceExplanationRepository extends JpaRepository<AttendanceExplanation, UUID> {
	Optional<AttendanceExplanation> findByIdAndTenantId(UUID id, UUID tenantId);
	List<AttendanceExplanation> findByTenantIdAndWorkDateBetween(UUID tenantId, LocalDate from, LocalDate to);
	boolean existsByTenantIdAndWorkDateBetweenAndStatus(UUID tenantId, LocalDate from, LocalDate to, String status);
}
interface AttendanceMonthClosureRepository extends JpaRepository<AttendanceMonthClosure, UUID> {
	boolean existsByTenantIdAndYearAndMonth(UUID tenantId, int year, int month);
	Optional<AttendanceMonthClosure> findByTenantIdAndYearAndMonth(UUID tenantId, int year, int month);
}
interface AttendanceMonthLineRepository extends JpaRepository<AttendanceMonthLine, UUID> {
	List<AttendanceMonthLine> findByClosureIdOrderByEmployeeId(UUID closureId);
}
interface DailyAttendanceRepository extends JpaRepository<DailyAttendance, UUID> {
	List<DailyAttendance> findByTenantIdAndWorkDateBetween(UUID tenantId, LocalDate from, LocalDate to);
	List<DailyAttendance> findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to);
}
interface TimesheetReviewRepository extends JpaRepository<TimesheetReview, UUID> {
	Optional<TimesheetReview> findByTenantIdAndOrgUnitIdAndYearAndMonth(UUID tenantId, UUID orgUnitId, int year, int month);
	List<TimesheetReview> findByTenantIdAndYearAndMonth(UUID tenantId, int year, int month);
}
interface TimesheetDisputeRepository extends JpaRepository<TimesheetDispute, UUID> {
	Optional<TimesheetDispute> findByIdAndTenantId(UUID id, UUID tenantId);
	List<TimesheetDispute> findByTenantIdAndWorkDateBetweenOrderByWorkDate(UUID tenantId, LocalDate from, LocalDate to);
	boolean existsByTenantIdAndOrgUnitIdAndWorkDateBetweenAndStatus(UUID tenantId, UUID orgUnitId, LocalDate from, LocalDate to, String status);
}
interface PunchVoidRepository extends JpaRepository<PunchVoid, UUID> {
	boolean existsByPunchId(UUID punchId);
}
interface ManualPunchEntryRepository extends JpaRepository<ManualPunchEntry, UUID> {}
interface SiteWifiRepository extends JpaRepository<SiteWifi, UUID> {
	Optional<SiteWifi> findByTenantIdAndBssid(UUID tenantId, String bssid);
	Optional<SiteWifi> findByIdAndTenantId(UUID id, UUID tenantId);
	List<SiteWifi> findByTenantIdAndWorkSiteIdOrderByBssid(UUID tenantId, UUID workSiteId);
}
interface KioskRepository extends JpaRepository<Kiosk, UUID> {
	Optional<Kiosk> findByKeyHash(String keyHash);
	Optional<Kiosk> findByIdAndTenantId(UUID id, UUID tenantId);
	List<Kiosk> findByTenantIdOrderByName(UUID tenantId);
}
