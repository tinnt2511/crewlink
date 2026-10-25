package vn.crewlink.groups.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CreateGroupRequest(@NotBlank @Size(max = 255) String name, @Size(max = 2000) String description,
		@NotBlank String type, @NotBlank String visibility, UUID parentId) {}
record UpdateGroupRequest(@Size(max = 255) String name, @Size(max = 2000) String description, String visibility) {}
record ReviewJoinRequest(@NotNull Boolean approve) {}
record ChangeRoleRequest(@NotBlank String role) {}
record AddMemberRequest(@NotNull UUID employeeId) {}
/** {@code parentId = null} đưa nhóm lên gốc của cây. */
record MoveGroupRequest(UUID parentId) {}
record GroupView(UUID id, String name, String description, String type, String visibility,
		UUID parentId, UUID createdBy, Instant createdAt) {}
/** Một nút của cây nhóm; {@code parentId} rỗng nếu là gốc hoặc nhóm cha đã bị xoá. */
record GroupTreeView(UUID id, String name, String type, String visibility, UUID parentId, long memberCount) {}
record GroupMemberView(UUID employeeId, String fullName, String role, Instant joinedAt) {}
record JoinRequestView(UUID id, UUID employeeId, String status, Instant createdAt) {}
/** Quan hệ của người gọi với nhóm: {@code role} rỗng nếu chưa là thành viên, {@code pendingRequestId} nếu đang chờ duyệt. */
record MyMembershipView(String role, UUID pendingRequestId) {}
/** {@code joined = false} nghĩa là nhóm riêng tư, đang chờ duyệt yêu cầu {@code requestId}. */
record JoinResult(boolean joined, UUID requestId) {}
