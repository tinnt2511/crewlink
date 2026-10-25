package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/**
 * Một sự kiện hoặc một chuỗi sự kiện lặp. Buổi lặp không lưu thành bản ghi riêng (ADR-004): chúng được tính
 * từ {@code startAt} + {@code recurrenceRule}, ngoại lệ từng buổi nằm ở {@link EventOverride}.
 */
@Entity
@Table(name = "calendar_events")
class CalendarEvent extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	private UUID groupId;
	@Column(nullable = false) private String audience;
	@Column(nullable = false) private String title;
	private String description;
	@Column(nullable = false) private String type;
	@Column(nullable = false) private Instant startAt;
	@Column(nullable = false) private Instant endAt;
	private String location;
	private String onlineLink;
	private String recurrenceRule;
	private Integer maxAttendees;
	private Integer reminderMinutes;
	@Column(nullable = false) private String status = "SCHEDULED";
	@Column(nullable = false) private UUID createdBy;

	protected CalendarEvent() {}

	CalendarEvent(UUID tenantId, UUID groupId, String audience, UUID createdBy) {
		this.tenantId = tenantId; this.groupId = groupId; this.audience = audience; this.createdBy = createdBy;
	}

	void apply(String title, String description, String type, Instant startAt, Instant endAt, String location,
			String onlineLink, String recurrenceRule, Integer maxAttendees, Integer reminderMinutes) {
		this.title = title; this.description = description; this.type = type; this.startAt = startAt; this.endAt = endAt;
		this.location = location; this.onlineLink = onlineLink; this.recurrenceRule = recurrenceRule;
		this.maxAttendees = maxAttendees; this.reminderMinutes = reminderMinutes;
	}

	void cancel() { this.status = "CANCELLED"; }
	boolean isScheduled() { return "SCHEDULED".equals(status); }
	boolean isRecurring() { return recurrenceRule != null; }

	public UUID getTenantId() { return tenantId; }
	public UUID getGroupId() { return groupId; }
	public String getAudience() { return audience; }
	public String getTitle() { return title; }
	public String getDescription() { return description; }
	public String getType() { return type; }
	public Instant getStartAt() { return startAt; }
	public Instant getEndAt() { return endAt; }
	public String getLocation() { return location; }
	public String getOnlineLink() { return onlineLink; }
	public String getRecurrenceRule() { return recurrenceRule; }
	public Integer getMaxAttendees() { return maxAttendees; }
	public Integer getReminderMinutes() { return reminderMinutes; }
	public String getStatus() { return status; }
	public UUID getCreatedBy() { return createdBy; }
}
