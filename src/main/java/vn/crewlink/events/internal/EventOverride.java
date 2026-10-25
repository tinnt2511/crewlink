package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Ngoại lệ của một buổi trong chuỗi lặp: huỷ riêng buổi đó hoặc dời giờ buổi đó. */
@Entity
@Table(name = "event_overrides")
class EventOverride extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID eventId;
	@Column(nullable = false) private Instant originalStart;
	@Column(nullable = false) private boolean cancelled;
	private Instant newStart;
	private Instant newEnd;

	protected EventOverride() {}

	EventOverride(UUID tenantId, UUID eventId, Instant originalStart) {
		this.tenantId = tenantId; this.eventId = eventId; this.originalStart = originalStart;
	}

	void cancelOccurrence() { this.cancelled = true; this.newStart = null; this.newEnd = null; }

	void move(Instant newStart, Instant newEnd) { this.cancelled = false; this.newStart = newStart; this.newEnd = newEnd; }

	public UUID getEventId() { return eventId; }
	public Instant getOriginalStart() { return originalStart; }
	public boolean isCancelled() { return cancelled; }
	public Instant getNewStart() { return newStart; }
	public Instant getNewEnd() { return newEnd; }
}
