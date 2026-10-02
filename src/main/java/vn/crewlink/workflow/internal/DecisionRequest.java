package vn.crewlink.workflow.internal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record DecisionRequest(@NotNull DecisionValue decision, @Size(max = 2000) String comment) {}
