package vn.crewlink.groups;

import java.time.Instant;
import java.util.UUID;

/**
 * Phát mỗi khi nhân viên vào nhóm, đổi vai trò hoặc rời nhóm, để read model đồ thị
 * (quan hệ MEMBER_OF) và module sự kiện cập nhật theo. {@code role == null} nghĩa là đã rời nhóm.
 * {@code occurredAt} giúp consumer bỏ qua bản tin cũ đến muộn.
 */
public record GroupMembershipChanged(UUID tenantId, UUID groupId, UUID employeeId, String role, Instant occurredAt) {}
