package vn.crewlink.contract.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record TemplateRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String code,
		@NotBlank String name, @NotBlank @Size(max = 100000) String body,
		/** Thời hạn hợp đồng tính bằng tháng; bỏ trống nếu mẫu không xác định thời hạn. */
		@jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(120) Integer termMonths) {}
record TemplateTextView(String body) {}
record TemplateView(UUID id, UUID tenantId, String code, int version, String name, String body, Integer termMonths) {}
record ContractRequest(@NotNull UUID employeeId, @NotNull UUID templateId,
		@NotNull LocalDate effectiveFrom, LocalDate effectiveTo, UUID parentContractId) {}
record ContractView(UUID id, UUID tenantId, UUID employeeId, UUID templateId, UUID parentContractId,
		String kind, LocalDate effectiveFrom, LocalDate effectiveTo, String status,
		UUID generatedFileId, UUID signedFileId, UUID signatureRequestId) {}
record AlertView(UUID id, UUID tenantId, UUID contractId, LocalDate dueOn) {}
record SignerRequest(@NotNull UUID signerUserId) {}
