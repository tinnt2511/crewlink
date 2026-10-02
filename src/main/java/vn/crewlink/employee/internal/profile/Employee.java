package vn.crewlink.employee.internal.profile;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Hồ sơ nhân sự gốc. Trường nhạy cảm (CCCD...) hậu tố {@code _enc} — mã hoá tầng ứng dụng (AES-256-GCM). */
@Entity
@Table(name = "employees")
public class Employee extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(nullable = false, length = 50)
	private String code;

	@Column(name = "full_name", nullable = false)
	private String fullName;

	@Column(name = "birth_date")
	private LocalDate birthDate;

	@Column(name = "national_id_enc")
	private String nationalIdEnc;

	@Column(length = 500)
	private String address;

	private String phone;

	private String email;

	@Column(name = "avatar_url")
	private String avatarUrl;

	@Column(name = "social_phone_visible", nullable = false)
	private boolean socialPhoneVisible;

	@Column(name = "social_email_visible", nullable = false)
	private boolean socialEmailVisible;

	@Column(name = "social_birth_date_visible", nullable = false)
	private boolean socialBirthDateVisible;

	@Column(name = "hired_at")
	private LocalDate hiredAt;

	@Column(name = "terminated_at")
	private LocalDate terminatedAt;

	@Column(nullable = false, length = 30)
	private String status = "ACTIVE";

	protected Employee() {
	}

	public Employee(UUID tenantId, String code, String fullName, LocalDate birthDate, String phone, String email, String avatarUrl, LocalDate hiredAt) {
		this.tenantId = tenantId;
		this.code = code;
		this.fullName = fullName;
		this.birthDate = birthDate;
		this.phone = phone;
		this.email = email;
		this.avatarUrl = avatarUrl;
		this.hiredAt = hiredAt;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getCode() {
		return code;
	}

	public String getFullName() {
		return fullName;
	}

	public LocalDate getBirthDate() {
		return birthDate;
	}

	public String getNationalIdEnc() {
		return nationalIdEnc;
	}

	public String getAddress() { return address; }

	void updateIdentity(String address, String ciphertext, boolean replaceNationalId) {
		this.address = address;
		if (replaceNationalId) this.nationalIdEnc = ciphertext;
	}

	public String getPhone() {
		return phone;
	}

	public String getEmail() {
		return email;
	}

	public String getAvatarUrl() {
		return avatarUrl;
	}

	public boolean isSocialPhoneVisible() { return socialPhoneVisible; }
	public boolean isSocialEmailVisible() { return socialEmailVisible; }
	public boolean isSocialBirthDateVisible() { return socialBirthDateVisible; }

	void updateSocialVisibility(boolean phone, boolean email, boolean birthDate) {
		socialPhoneVisible = phone;
		socialEmailVisible = email;
		socialBirthDateVisible = birthDate;
	}

	public LocalDate getHiredAt() {
		return hiredAt;
	}

	public LocalDate getTerminatedAt() {
		return terminatedAt;
	}

	public String getStatus() {
		return status;
	}

	public void updateProfile(String fullName, LocalDate birthDate, String phone, String email, String avatarUrl, String status) {
		this.fullName = fullName;
		this.birthDate = birthDate;
		this.phone = phone;
		this.email = email;
		this.avatarUrl = avatarUrl;
		if (status != null && !status.isBlank()) {
			this.status = status;
		}
	}
}
