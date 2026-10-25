package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * {@code approverSource} mặc định {@code FIXED}: dùng {@code approverUserIds}. {@code ORG_TREE}: người duyệt lấy theo cây tổ chức
 * ({@code orgLevels} cấp); {@code onGraphFailure} {@code FALLBACK} (quay về {@code approverUserIds}) hoặc {@code REJECT} (từ chối nộp đơn);
 * {@code escalateAfterHours} mặc định 24.
 */
record FlowRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}") String documentType,
		@Size(max = 20) List<@NotNull UUID> approverUserIds,
		@Pattern(regexp = "FIXED|ORG_TREE") String approverSource,
		@Min(1) @Max(10) Integer orgLevels,
		@Pattern(regexp = "FALLBACK|REJECT") String onGraphFailure,
		@Min(1) @Max(720) Integer escalateAfterHours) {}
