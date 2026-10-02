package vn.crewlink.catalog.internal.common;

import java.time.LocalDate;
import java.time.LocalTime;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record CatalogItemRequest(@NotNull CatalogKind kind,
		@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,50}") String code,
		@NotBlank @Size(max = 255) String name,
		LocalDate holidayDate, LocalTime shiftStart, LocalTime shiftEnd,
		@NotNull Boolean active) {}
