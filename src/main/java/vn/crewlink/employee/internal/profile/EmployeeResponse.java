package vn.crewlink.employee.internal.profile;

import java.time.LocalDate;
import java.util.UUID;

public record EmployeeResponse(
		UUID id,
		UUID tenantId,
		String code,
		String fullName,
		LocalDate birthDate,
		String phone,
		String email,
		String avatarUrl,
		String address,
		String nationalId,
		LocalDate hiredAt,
		LocalDate terminatedAt,
		String status) {
}
