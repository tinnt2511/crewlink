package vn.crewlink.leave.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID> {
	Optional<LeaveRequest> findByIdAndTenantId(UUID id, UUID tenantId);
	List<LeaveRequest> findByTenantIdAndEmployeeIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
			UUID tenantId, UUID employeeId, LocalDate to, LocalDate from);
}
