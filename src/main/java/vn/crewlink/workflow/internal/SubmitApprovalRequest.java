package vn.crewlink.workflow.internal;

import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record SubmitApprovalRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String documentType,
		@NotNull UUID documentId) {}
