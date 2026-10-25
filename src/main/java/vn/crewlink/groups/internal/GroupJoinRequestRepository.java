package vn.crewlink.groups.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface GroupJoinRequestRepository extends JpaRepository<GroupJoinRequest, UUID> {
	Optional<GroupJoinRequest> findByIdAndGroupId(UUID id, UUID groupId);
	boolean existsByGroupIdAndEmployeeIdAndStatus(UUID groupId, UUID employeeId, String status);
	Optional<GroupJoinRequest> findByGroupIdAndEmployeeIdAndStatus(UUID groupId, UUID employeeId, String status);
	List<GroupJoinRequest> findByGroupIdAndStatusOrderByCreatedAt(UUID groupId, String status);
}
