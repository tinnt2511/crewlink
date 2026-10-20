package vn.crewlink.roster;

import java.time.Instant;
import java.util.UUID;

/** Kỹ năng được tạo/đổi tên. */
public record SkillChanged(UUID tenantId, UUID skillId, String code, String name, Instant occurredAt) {}
