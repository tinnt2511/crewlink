package vn.crewlink.employee.internal.profile;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateEmployeeRequest(
		@NotNull UUID tenantId,
		@NotBlank String code,
		@NotBlank String fullName,
		LocalDate birthDate,
		String phone,
		String email,
		String avatarUrl,
		@NotNull LocalDate hiredAt) {
}
