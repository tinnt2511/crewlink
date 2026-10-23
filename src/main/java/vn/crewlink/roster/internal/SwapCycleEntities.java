package vn.crewlink.roster.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "roster_swap_cycles")
class SwapCycleProposal extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "proposer_employee_id", nullable = false) private UUID proposerEmployeeId;
	@Column(nullable = false, length = 20) private String status;
	@Column(nullable = false) private Instant expiresAt;
	private Instant resolvedAt;
	private String reason;
	protected SwapCycleProposal() {}
	SwapCycleProposal(UUID tenantId, UUID proposerEmployeeId, Instant expiresAt) {
		this.tenantId = tenantId; this.proposerEmployeeId = proposerEmployeeId; this.status = "PROPOSED";
		this.expiresAt = expiresAt;
	}
	UUID getTenantId() { return tenantId; }
	UUID getProposerEmployeeId() { return proposerEmployeeId; }
	String getStatus() { return status; }
	Instant getExpiresAt() { return expiresAt; }
	Instant getResolvedAt() { return resolvedAt; }
	String getReason() { return reason; }
	void resolve(String nextStatus, String nextReason) { status = nextStatus; reason = nextReason; resolvedAt = Instant.now(); }
}

@Entity
@Table(name = "roster_swap_cycle_steps")
class SwapCycleStepEntity extends BaseEntity {
	@Column(name = "cycle_id", nullable = false) private UUID cycleId;
	@Column(name = "sequence_no", nullable = false) private int sequenceNo;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "gives_slot_id", nullable = false) private UUID givesSlotId;
	@Column(name = "receives_slot_id", nullable = false) private UUID receivesSlotId;
	protected SwapCycleStepEntity() {}
	SwapCycleStepEntity(UUID cycleId, int sequenceNo, UUID employeeId, UUID givesSlotId, UUID receivesSlotId) {
		this.cycleId = cycleId; this.sequenceNo = sequenceNo; this.employeeId = employeeId;
		this.givesSlotId = givesSlotId; this.receivesSlotId = receivesSlotId;
	}
	UUID getCycleId() { return cycleId; }
	int getSequenceNo() { return sequenceNo; }
	UUID getEmployeeId() { return employeeId; }
	UUID getGivesSlotId() { return givesSlotId; }
	UUID getReceivesSlotId() { return receivesSlotId; }
}

@Entity
@Table(name = "roster_swap_cycle_participants")
class SwapCycleParticipant extends BaseEntity {
	@Column(name = "cycle_id", nullable = false) private UUID cycleId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(nullable = false, length = 20) private String status;
	private Instant respondedAt;
	private String reason;
	protected SwapCycleParticipant() {}
	SwapCycleParticipant(UUID cycleId, UUID employeeId) { this.cycleId = cycleId; this.employeeId = employeeId; this.status = "PENDING"; }
	UUID getCycleId() { return cycleId; }
	UUID getEmployeeId() { return employeeId; }
	String getStatus() { return status; }
	Instant getRespondedAt() { return respondedAt; }
	String getReason() { return reason; }
	void respond(String nextStatus, String nextReason) { status = nextStatus; reason = nextReason; respondedAt = Instant.now(); }
}
