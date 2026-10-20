package vn.crewlink.policy.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record PolicyRequest(@NotBlank @Pattern(regexp = "SALARY|OVERTIME|ALLOWANCE|LEAVE") String type,
		@NotBlank @Size(max = 255) String name, Map<String, Object> value) {}
record AssignmentRequest(@NotBlank @Pattern(regexp = "TENANT|ORG_UNIT|POSITION|EMPLOYEE") String targetType, UUID targetId,
		@NotNull LocalDate effectiveFrom, LocalDate effectiveTo) {}
record EndAssignmentRequest(@NotNull LocalDate effectiveTo) {}
record AssignmentView(UUID id, String targetType, UUID targetId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
record PolicyView(UUID id, UUID tenantId, String type, String name, Map<String, Object> value, List<AssignmentView> assignments) {}
