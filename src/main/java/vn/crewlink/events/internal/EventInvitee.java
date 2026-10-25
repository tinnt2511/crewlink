package vn.crewlink.events.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Người được mời của sự kiện chế độ "chỉ người được mời"; luôn là thành viên của nhóm tổ chức. */
@Entity
@Table(name = "event_invitees")
class EventInvitee extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID eventId;
	@Column(nullable = false) private UUID employeeId;

	protected EventInvitee() {}

	EventInvitee(UUID tenantId, UUID eventId, UUID employeeId) {
		this.tenantId = tenantId; this.eventId = eventId; this.employeeId = employeeId;
	}

	public UUID getEventId() { return eventId; }
	public UUID getEmployeeId() { return employeeId; }
}
