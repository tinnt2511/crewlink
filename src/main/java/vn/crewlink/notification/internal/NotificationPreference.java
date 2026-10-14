package vn.crewlink.notification.internal;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "notification_preference")
class NotificationPreference extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "subject_type", nullable = false, length = 30)
	private String subjectType;

	@Column(name = "subject_id", nullable = false)
	private UUID subjectId;

	@Column(name = "in_app_enabled", nullable = false)
	private boolean inAppEnabled;

	@Column(name = "mail_enabled", nullable = false)
	private boolean mailEnabled;

	@Column(name = "push_enabled", nullable = false)
	private boolean pushEnabled;

	protected NotificationPreference() {
	}

	NotificationPreference(UUID tenantId, UUID userId, boolean inAppEnabled, boolean mailEnabled, boolean pushEnabled) {
		this.tenantId = tenantId;
		this.subjectType = "USER";
		this.subjectId = userId;
		this.inAppEnabled = inAppEnabled;
		this.mailEnabled = mailEnabled;
		this.pushEnabled = pushEnabled;
	}

	void replaceFlags(boolean inAppEnabled, boolean mailEnabled, boolean pushEnabled) {
		this.inAppEnabled = inAppEnabled;
		this.mailEnabled = mailEnabled;
		this.pushEnabled = pushEnabled;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public UUID getSubjectId() {
		return subjectId;
	}

	public boolean isInAppEnabled() {
		return inAppEnabled;
	}

	public boolean isMailEnabled() {
		return mailEnabled;
	}

	public boolean isPushEnabled() {
		return pushEnabled;
	}
}
