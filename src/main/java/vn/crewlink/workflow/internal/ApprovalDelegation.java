package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_delegations")
class ApprovalDelegation extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;
	@Column(name = "principal_user_id", nullable = false, updatable = false)
	private UUID principalUserId;
	@Column(name = "delegate_user_id", nullable = false, updatable = false)
	private UUID delegateUserId;
	@Column(name = "effective_from", nullable = false, updatable = false)
	private LocalDate effectiveFrom;
	@Column(name = "effective_to", updatable = false)
	private LocalDate effectiveTo;
	@Column(updatable = false, length = 500)
	private String reason;
	@Column(name = "revoked_at")
	private Instant revokedAt;
	protected ApprovalDelegation() {}
	ApprovalDelegation(UUID tenantId, UUID principalUserId, UUID delegateUserId,
			LocalDate effectiveFrom, LocalDate effectiveTo, String reason) {
		this.tenantId = tenantId; this.principalUserId = principalUserId; this.delegateUserId = delegateUserId;
		this.effectiveFrom = effectiveFrom; this.effectiveTo = effectiveTo; this.reason = reason;
	}
	void revoke() { revokedAt = Instant.now(); }
	public UUID getTenantId() { return tenantId; }
	public UUID getPrincipalUserId() { return principalUserId; }
	public UUID getDelegateUserId() { return delegateUserId; }
	public LocalDate getEffectiveFrom() { return effectiveFrom; }
	public LocalDate getEffectiveTo() { return effectiveTo; }
	public String getReason() { return reason; }
	public Instant getRevokedAt() { return revokedAt; }
}
