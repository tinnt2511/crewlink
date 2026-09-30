package vn.crewlink.iam.internal.role;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, UUID> {

	List<RoleAssignment> findByUserId(UUID userId);

	default List<RoleAssignment> findActiveByUserId(UUID userId) {
		java.time.LocalDate today = java.time.LocalDate.now();
		return findByUserId(userId).stream()
				.filter(a -> !a.getValidFrom().isAfter(today))
				.filter(a -> a.getValidTo() == null || a.getValidTo().isAfter(today))
				.toList();
	}
}
