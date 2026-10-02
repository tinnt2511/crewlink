package vn.crewlink.catalog.internal.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

record CatalogItemResponse(UUID id, UUID tenantId, CatalogKind kind, String code, String name,
		LocalDate holidayDate, LocalTime shiftStart, LocalTime shiftEnd, boolean active,
		Instant createdAt, Instant updatedAt) {}
