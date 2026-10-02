package vn.crewlink.employee.internal.emergency;

import java.time.Instant;
import java.util.UUID;

record EmergencyContactResponse(UUID id, UUID employeeId, String fullName, String relationship,
		String phone, String alternatePhone, String notes, boolean primary,
		Instant createdAt, Instant updatedAt) {}
