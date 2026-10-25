package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/**
 * Trả lời tham dự và điểm danh của một người cho một buổi. {@code occurrenceKey} là giờ bắt đầu gốc của buổi
 * (trước khi bị dời), nên dời giờ một buổi không làm mất câu trả lời.
 */
@Entity
@Table(name = "event_rsvps")
class EventRsvp extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID eventId;
	@Column(nullable = false) private Instant occurrenceKey;
	@Column(nullable = false) private UUID employeeId;
	@Column(nullable = false) private String status;
	@Column(nullable = false) private boolean checkedIn;
	private Instant checkedInAt;

	protected EventRsvp() {}

	EventRsvp(UUID tenantId, UUID eventId, Instant occurrenceKey, UUID employeeId, String status) {
		this.tenantId = tenantId; this.eventId = eventId; this.occurrenceKey = occurrenceKey;
		this.employeeId = employeeId; this.status = status;
	}

	void respond(String status) { this.status = status; }

	void markPresent(boolean present, Instant at) {
		this.checkedIn = present;
		this.checkedInAt = present ? at : null;
	}

	public UUID getEventId() { return eventId; }
	public Instant getOccurrenceKey() { return occurrenceKey; }
	public UUID getEmployeeId() { return employeeId; }
	public String getStatus() { return status; }
	public boolean isCheckedIn() { return checkedIn; }
}
