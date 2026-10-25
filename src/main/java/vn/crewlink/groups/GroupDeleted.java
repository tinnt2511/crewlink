package vn.crewlink.groups;

import java.time.Instant;
import java.util.UUID;

/** Phát khi nhóm bị xoá mềm, để module sự kiện huỷ lịch tương lai của nhóm mà không phải gọi thẳng sang đây. */
public record GroupDeleted(UUID tenantId, UUID groupId, Instant occurredAt) {}
