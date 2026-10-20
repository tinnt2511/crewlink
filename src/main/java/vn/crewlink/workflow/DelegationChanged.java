package vn.crewlink.workflow;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Ủy quyền phê duyệt được tạo hoặc thu hồi ({@code revoked = true}); định danh theo tài khoản (user). */
public record DelegationChanged(UUID tenantId, UUID delegationId, UUID principalUserId, UUID delegateUserId,
		LocalDate effectiveFrom, LocalDate effectiveTo, boolean revoked, Instant occurredAt) {}
