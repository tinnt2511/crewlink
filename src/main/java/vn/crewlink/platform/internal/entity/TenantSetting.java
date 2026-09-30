package vn.crewlink.platform.internal.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import vn.crewlink.platform.BaseEntity;
import vn.crewlink.platform.SettingType;

@Entity
@Table(
		name = "tenant_settings",
		uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "setting_key"})
)
public class TenantSetting extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "setting_key", nullable = false, length = 100)
	private String settingKey;

	@Column(name = "setting_value", nullable = false, columnDefinition = "TEXT")
	private String settingValue;

	@Enumerated(EnumType.STRING)
	@Column(name = "value_type", nullable = false, length = 30)
	private SettingType valueType = SettingType.STRING;

	protected TenantSetting() {
	}

	public TenantSetting(UUID tenantId, String settingKey, String settingValue, SettingType valueType) {
		this.tenantId = tenantId;
		this.settingKey = settingKey;
		this.settingValue = settingValue;
		this.valueType = valueType;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getSettingKey() {
		return settingKey;
	}

	public String getSettingValue() {
		return settingValue;
	}

	public void setSettingValue(String settingValue) {
		this.settingValue = settingValue;
	}

	public SettingType getValueType() {
		return valueType;
	}
}
