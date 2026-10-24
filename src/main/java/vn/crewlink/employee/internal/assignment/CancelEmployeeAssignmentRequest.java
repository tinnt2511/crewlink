package vn.crewlink.employee.internal.assignment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CancelEmployeeAssignmentRequest(@NotBlank @Size(max = 500) String reason) {
}
