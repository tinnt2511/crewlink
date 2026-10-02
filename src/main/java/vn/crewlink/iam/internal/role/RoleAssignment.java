package vn.crewlink.iam.internal.role;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Gán role cho user theo phạm vi (ADR-004): {@code scope_type} = SELF /
 * ORG_UNIT / WORK_SITE / COMPANY.
 */
@Entity
@Table(name = "role_assignments")
public class RoleAssignment {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.TIME)
	@Column(nullable = false, updatable = false)
	private UUID id;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Column(name = "role_id", nullable = false)
	private UUID roleId;

	@Column(name = "scope_type", nullable = false, length = 30)
	private String scopeType;

	@Column(name = "scope_id")
	private UUID scopeId;

	@Column(name = "valid_from", nullable = false)
	private LocalDate validFrom;

	@Column(name = "valid_to")
	private LocalDate validTo;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected RoleAssignment() {
	}

	public RoleAssignment(UUID userId, UUID roleId, String scopeType, UUID scopeId, LocalDate validFrom) {
		this.userId = userId;
		this.roleId = roleId;
		this.scopeType = scopeType;
		this.scopeId = scopeId;
		this.validFrom = validFrom;
	}

	public UUID getId() {
		return id;
	}

	public UUID getUserId() {
		return userId;
	}

	public UUID getRoleId() {
		return roleId;
	}

	public String getScopeType() {
		return scopeType;
	}

	public UUID getScopeId() {
		return scopeId;
	}

	public LocalDate getValidFrom() {
		return validFrom;
	}

	public LocalDate getValidTo() {
		return validTo;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void revoke(LocalDate validTo) {
		if (validTo == null || !validTo.isAfter(validFrom)) throw new IllegalArgumentException("Ngày thu hồi phải sau ngày hiệu lực");
		this.validTo = validTo;
	}
}
