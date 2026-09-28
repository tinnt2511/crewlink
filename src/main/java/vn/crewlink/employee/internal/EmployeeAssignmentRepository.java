package vn.crewlink.employee.internal;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface EmployeeAssignmentRepository extends JpaRepository<EmployeeAssignment, UUID> {

	@Query("""
			select a from EmployeeAssignment a
			where a.employeeId = :employeeId
			and a.effectiveFrom <= :onDate
			and (a.effectiveTo is null or a.effectiveTo > :onDate)
			""")
	Optional<EmployeeAssignment> findCurrent(@Param("employeeId") UUID employeeId, @Param("onDate") LocalDate onDate);

	Optional<EmployeeAssignment> findByEmployeeIdAndEffectiveToIsNull(UUID employeeId);
}
