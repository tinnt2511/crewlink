package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import jakarta.validation.constraints.NotNull;

record ActivateFlowRequest(@NotNull LocalDate effectiveFrom) {}
