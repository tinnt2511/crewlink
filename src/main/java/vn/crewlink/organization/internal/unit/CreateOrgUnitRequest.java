package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

record CreateOrgUnitRequest(
		@NotNull UUID tenantId,
		@NotBlank @jakarta.validation.constraints.Size(max = 50, message = "Mã đơn vị tối đa 50 ký tự") String code,
		@NotBlank String name,
		UUID parentId,
		UUID headEmployeeId,
		@NotNull LocalDate effectiveFrom) {
}
