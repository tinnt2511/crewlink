package vn.crewlink.employee.internal.dependent;

import java.time.LocalDate;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

record DependentRequest(
		@NotBlank @Size(max = 255) String fullName,
		@NotNull DependentRelationship relationship,
		@NotNull @PastOrPresent LocalDate birthDate,
		@Size(max = 30) String identityNumber,
		@Size(max = 20) String taxCode,
		@NotNull LocalDate deductionFrom,
		LocalDate deductionTo) {
}
