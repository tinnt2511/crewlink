package vn.crewlink.groups.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface GroupMemberRoleHistoryRepository extends JpaRepository<GroupMemberRoleHistory, UUID> {
	Optional<GroupMemberRoleHistory> findByGroupIdAndEmployeeIdAndEffectiveToIsNull(UUID groupId, UUID employeeId);
}
