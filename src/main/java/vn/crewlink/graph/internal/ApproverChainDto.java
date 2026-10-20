package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record ApproverStep(int level, UUID orgUnitId, String orgUnitName, UUID approverEmployeeId, String code, String fullName,
		UUID managerEmployeeId, boolean delegated, UUID delegationId) {}
record ApproverChain(UUID employeeId, LocalDate date, UUID orgUnitId, String orgUnitName, List<ApproverStep> approvers) {}
