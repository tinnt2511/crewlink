package vn.crewlink.notification.internal;

import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "notification_template")
class NotificationTemplate extends BaseEntity {

	@Column(name = "tenant_id")
	private UUID tenantId;

	@Column(nullable = false, length = 100)
	private String code;

	@Column(name = "channel_default", nullable = false, length = 100)
	private String channelDefault;

	@Column(name = "title_template", nullable = false, length = 500)
	private String titleTemplate;

	@Column(name = "body_template", nullable = false)
	private String bodyTemplate;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "data_schema", nullable = false, columnDefinition = "jsonb")
	private List<String> dataSchema;

	@Column(nullable = false, length = 10)
	private String locale;

	@Column(nullable = false)
	private boolean active;

	protected NotificationTemplate() {
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getCode() {
		return code;
	}

	public String getChannelDefault() {
		return channelDefault;
	}

	public String getTitleTemplate() {
		return titleTemplate;
	}

	public String getBodyTemplate() {
		return bodyTemplate;
	}

	public List<String> getDataSchema() {
		return dataSchema;
	}

	public String getLocale() {
		return locale;
	}

	public boolean isActive() {
		return active;
	}
}
