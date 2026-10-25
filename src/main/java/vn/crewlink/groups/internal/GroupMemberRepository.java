package vn.crewlink.groups.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {
	Optional<GroupMember> findByGroupIdAndEmployeeId(UUID groupId, UUID employeeId);
	List<GroupMember> findByGroupIdOrderByCreatedAt(UUID groupId);
	List<GroupMember> findByTenantIdAndEmployeeId(UUID tenantId, UUID employeeId);
	long countByGroupIdAndRole(UUID groupId, String role);
}
