package vn.crewlink.employee.internal.dependent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

record DependentResponse(UUID id, UUID employeeId, String fullName, DependentRelationship relationship,
		LocalDate birthDate, String identityNumber, String taxCode, LocalDate deductionFrom,
		LocalDate deductionTo, Instant createdAt, Instant updatedAt) {
}
