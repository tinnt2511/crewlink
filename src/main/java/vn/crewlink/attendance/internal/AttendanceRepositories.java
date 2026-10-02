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
	boolean existsByEmployeeIdAndWorkDate(UUID employeeId, LocalDate workDate);
	List<ShiftSchedule> findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(
			UUID tenantId, UUID employeeId, LocalDate from, LocalDate to);
}
interface AttendancePunchRepository extends JpaRepository<AttendancePunch, UUID> {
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
