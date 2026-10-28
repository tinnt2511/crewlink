package vn.crewlink.employee.internal.profile;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateEmployeeRequest(
		@NotNull UUID tenantId,
		@NotBlank String code,
		@NotBlank String fullName,
		@PastOrPresent LocalDate birthDate,
		@jakarta.validation.constraints.Pattern(regexp = "(\\+84|0)[0-9]{9,10}", message = "Số điện thoại không hợp lệ") String phone,
		@Email String email,
		String avatarUrl,
		@Size(max = 500) String address,
		@Pattern(regexp = "(?:[0-9]{9}|[0-9]{12})?") String nationalId,
		@NotNull LocalDate hiredAt) {
}
