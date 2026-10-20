package vn.crewlink.roster;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Toàn bộ kỹ năng hiện tại của nhân viên (skillId → level); consumer thay thế cả tập cạnh HAS_SKILL. */
public record EmployeeSkillsChanged(UUID tenantId, UUID employeeId, Map<UUID, Integer> levels, Instant occurredAt) {}
