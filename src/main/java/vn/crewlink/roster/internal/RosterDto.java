package vn.crewlink.roster.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record SkillRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String code, @NotBlank String name) {}
record SkillView(UUID id, UUID tenantId, String code, String name) {}
record RequirementRequest(@NotNull UUID skillId, @NotNull @Min(1) @Max(5) Integer minLevel) {}
record LineRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String code, @NotBlank String name,
		@Valid List<RequirementRequest> requirements) {}
record LineView(UUID id, UUID tenantId, String code, String name, Map<UUID, Integer> requirements) {}
record EmployeeSkillsRequest(@NotNull Map<UUID, @Min(1) @Max(5) Integer> levels) {}
record PositionRequirementsRequest(@NotNull Map<UUID, @Min(1) @Max(5) Integer> minLevels) {}
record EmployeeSkillsView(UUID employeeId, Map<UUID, Integer> levels) {}
record SlotRequest(@NotNull UUID lineId, @NotNull LocalDate workDate, @NotNull Instant startAt, @NotNull Instant endAt,
		Set<UUID> memberIds, @Min(0) @Max(100) Integer minMembers) {}
record MinMembersRequest(@NotNull @Min(0) @Max(100) Integer minMembers) {}
record SlotMembersRequest(@NotNull Set<UUID> memberIds) {}
record SlotView(UUID id, UUID tenantId, UUID lineId, LocalDate workDate, Instant startAt, Instant endAt, Set<UUID> memberIds, int minMembers) {}
record SwapWantRequest(@NotNull UUID employeeId, @NotNull UUID slotId) {}
record SwapWantView(UUID id, UUID tenantId, UUID employeeId, UUID slotId) {}
record SwapCycleStepRequest(@NotNull UUID employeeId, @NotNull UUID givesSlotId, @NotNull UUID receivesSlotId) {}
record SwapCycleProposalRequest(@NotNull UUID proposerEmployeeId, @Valid @NotNull List<SwapCycleStepRequest> steps,
		@Min(1) @Max(168) Integer expiryHours) {}
record SwapCycleResponseRequest(@NotNull UUID employeeId, @NotBlank @Pattern(regexp = "ACCEPT|REJECT") String decision,
		String reason) {}
record SwapCycleStepView(UUID employeeId, String employeeCode, String employeeName, UUID givesSlotId,
		LocalDate givesDate, String givesLineName, Instant givesStartAt, Instant givesEndAt,
		UUID receivesSlotId, LocalDate receivesDate, String receivesLineName, Instant receivesStartAt, Instant receivesEndAt) {}
record SwapCycleParticipantView(UUID employeeId, String employeeCode, String employeeName, String status,
		Instant respondedAt, String reason) {}
record SwapCycleProposalView(UUID id, UUID tenantId, String status, UUID proposerEmployeeId, Instant createdAt,
		Instant expiresAt, Instant resolvedAt, String reason, List<String> validationReasons,
		List<SwapCycleStepView> steps, List<SwapCycleParticipantView> participants) {}
