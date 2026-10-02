package vn.crewlink.employee.internal.emergency;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EmergencyContactRepository extends JpaRepository<EmergencyContact, UUID> {
	List<EmergencyContact> findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(UUID employeeId);
	Optional<EmergencyContact> findByIdAndEmployeeIdAndArchivedAtIsNull(UUID id, UUID employeeId);
	Optional<EmergencyContact> findByEmployeeIdAndPrimaryTrueAndArchivedAtIsNull(UUID employeeId);
}
