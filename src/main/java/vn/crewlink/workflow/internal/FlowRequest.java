package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record FlowRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String documentType,
		@NotEmpty @Size(max = 20) List<@NotNull UUID> approverUserIds) {}
