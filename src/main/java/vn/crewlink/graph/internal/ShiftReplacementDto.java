package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record ReplacementCandidate(UUID employeeId, String code, String fullName, double otHoursMonth, double otHoursAfter, int skillScore) {}
record ReplacementSuggestion(UUID slotId, LocalDate workDate, double slotHours, double otCapHours, List<ReplacementCandidate> candidates) {}
record SwapStep(UUID employeeId, String code, String fullName, UUID givesSlotId, UUID receivesSlotId) {}
record SwapCycle(int length, List<SwapStep> steps) {}
record SkillRisk(UUID skillId, String code, String name, int holders, int lines, int minQualifiedHolders,
		double betweenness, boolean singlePoint) {}
record CrossTrainingSuggestion(UUID skillId, String skillCode, String skillName, boolean singlePoint, UUID lineId, String lineName,
		int requiredLevel, int currentLevel, UUID employeeId, String employeeCode, String employeeName) {}
