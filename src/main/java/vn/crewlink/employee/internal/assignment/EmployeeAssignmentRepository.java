package vn.crewlink.employee.internal.assignment;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface EmployeeAssignmentRepository extends JpaRepository<EmployeeAssignment, UUID> {

	Optional<EmployeeAssignment> findByEmployeeIdAndEffectiveToIsNull(UUID employeeId);

	Optional<EmployeeAssignment> findByIdAndEmployeeId(UUID id, UUID employeeId);

	List<EmployeeAssignment> findByEmployeeIdAndStatusOrderByEffectiveFromDesc(UUID employeeId, String status);

	List<EmployeeAssignment> findByEmployeeIdOrderByEffectiveFromDesc(UUID employeeId);
}
