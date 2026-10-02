package vn.crewlink.audit.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "audit_entries")
class AuditEntry extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "aggregate_type", nullable = false, length = 80) private String aggregateType;
	@Column(name = "aggregate_id", nullable = false) private UUID aggregateId;
	@Column(nullable = false, length = 40) private String action;
	@Column(name = "changed_fields", nullable = false, columnDefinition = "text") private String changedFields;
	@Column(name = "actor_user_id") private UUID actorUserId;
	@Column(name = "occurred_at", nullable = false) private Instant occurredAt;
	protected AuditEntry() {}
	AuditEntry(UUID tenantId, String aggregateType, UUID aggregateId, String action,
			String changedFields, UUID actorUserId) {
		this.tenantId = tenantId; this.aggregateType = aggregateType; this.aggregateId = aggregateId;
		this.action = action; this.changedFields = changedFields; this.actorUserId = actorUserId;
		this.occurredAt = Instant.now();
	}
	public UUID getTenantId() { return tenantId; }
	public String getAggregateType() { return aggregateType; }
	public UUID getAggregateId() { return aggregateId; }
	public String getAction() { return action; }
	public String getChangedFields() { return changedFields; }
	public UUID getActorUserId() { return actorUserId; }
	public Instant getOccurredAt() { return occurredAt; }
}
