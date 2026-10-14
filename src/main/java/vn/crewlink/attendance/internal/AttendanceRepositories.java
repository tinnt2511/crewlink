package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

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
	List<AttendancePunch> findByTenantIdAndEmployeeIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
			UUID tenantId, UUID employeeId, Instant from, Instant to);
	Optional<AttendancePunch> findByTenantIdAndSourceAndExternalEventId(UUID tenantId, String source, String externalEventId);
	List<AttendancePunch> findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
			UUID tenantId, Instant from, Instant to);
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
