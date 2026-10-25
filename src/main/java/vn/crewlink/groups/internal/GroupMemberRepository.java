package vn.crewlink.groups.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {
	Optional<GroupMember> findByGroupIdAndEmployeeId(UUID groupId, UUID employeeId);
	List<GroupMember> findByGroupIdOrderByCreatedAt(UUID groupId);
	List<GroupMember> findByTenantIdAndEmployeeId(UUID tenantId, UUID employeeId);
	long countByGroupIdAndRole(UUID groupId, String role);

	/** Số thành viên của từng nhóm trong tenant: mỗi dòng {@code [groupId, count]}. */
	@Query("select m.groupId, count(m) from GroupMember m where m.tenantId = :tenantId group by m.groupId")
	List<Object[]> countByGroup(@Param("tenantId") UUID tenantId);
}
