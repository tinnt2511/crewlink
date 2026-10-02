package vn.crewlink.employee.internal.emergency;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record EmergencyContactRequest(
		@NotBlank @Size(max = 255) String fullName,
		@NotBlank @Size(max = 100) String relationship,
		@NotBlank @Pattern(regexp = "[+0-9 ()-]{6,30}") String phone,
		@Pattern(regexp = "[+0-9 ()-]{6,30}") String alternatePhone,
		@Size(max = 500) String notes,
		Boolean primary) {}
