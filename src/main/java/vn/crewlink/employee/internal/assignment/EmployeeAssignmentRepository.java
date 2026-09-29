package vn.crewlink.employee.internal.assignment;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface EmployeeAssignmentRepository extends JpaRepository<EmployeeAssignment, UUID> {

	Optional<EmployeeAssignment> findByEmployeeIdAndEffectiveToIsNull(UUID employeeId);
}
