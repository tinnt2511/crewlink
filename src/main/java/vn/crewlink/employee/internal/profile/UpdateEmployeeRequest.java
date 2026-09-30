package vn.crewlink.employee.internal.profile;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;

public record UpdateEmployeeRequest(
		@NotBlank String fullName,
		LocalDate birthDate,
		String phone,
		String email,
		String avatarUrl,
		String status) {
}
