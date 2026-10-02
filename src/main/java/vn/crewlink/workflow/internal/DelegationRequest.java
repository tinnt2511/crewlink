package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record DelegationRequest(@NotNull UUID delegateUserId, @NotNull LocalDate effectiveFrom,
		LocalDate effectiveTo, @Size(max = 500) String reason) {}
