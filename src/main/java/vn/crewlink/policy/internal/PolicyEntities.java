package vn.crewlink.policy.internal;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "policies")
class Policy extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 20) private String type;
	@Column(nullable = false) private String name;
	@JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> value;
	protected Policy() {}
	Policy(UUID tenantId, String type, String name, Map<String, Object> value) {
		this.tenantId = tenantId; this.type = type; this.name = name; this.value = value;
	}
	UUID getTenantId() { return tenantId; }
	String getType() { return type; }
	String getName() { return name; }
	Map<String, Object> getValue() { return value; }
}

@Entity
@Table(name = "policy_assignments")
class PolicyAssignment extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false) private UUID tenantId;
	@Column(name = "policy_id", nullable = false, updatable = false) private UUID policyId;
	@Column(name = "policy_type", nullable = false, updatable = false, length = 20) private String policyType;
	@Column(name = "target_type", nullable = false, updatable = false, length = 10) private String targetType;
	@Column(name = "target_id", nullable = false, updatable = false) private UUID targetId;
	@Column(name = "effective_from", nullable = false, updatable = false) private LocalDate effectiveFrom;
	@Column(name = "effective_to") private LocalDate effectiveTo;
	protected PolicyAssignment() {}
	PolicyAssignment(UUID tenantId, UUID policyId, String policyType, String targetType, UUID targetId, LocalDate from, LocalDate to) {
		this.tenantId = tenantId; this.policyId = policyId; this.policyType = policyType; this.targetType = targetType;
		this.targetId = targetId; this.effectiveFrom = from; this.effectiveTo = to;
	}
	void endAt(LocalDate date) { effectiveTo = date; }
	UUID getTenantId() { return tenantId; }
	UUID getPolicyId() { return policyId; }
	String getTargetType() { return targetType; }
	UUID getTargetId() { return targetId; }
	LocalDate getEffectiveFrom() { return effectiveFrom; }
	LocalDate getEffectiveTo() { return effectiveTo; }
}
