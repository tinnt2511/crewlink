package vn.crewlink.iam.internal.user;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Tài khoản đăng nhập. Tối đa 1-1 với một {@code employees.id} (FK ở tầng DB, không JPA relation xuyên module). */
@Entity
@Table(name = "users")
public class User extends BaseEntity {

	@Column(name = "employee_id")
	private UUID employeeId;

	@Column(nullable = false, unique = true, length = 20)
	private String phone;

	@Column(name = "password_hash", nullable = false)
	private String passwordHash;

	@Column(nullable = false, length = 30)
	private String status = "ACTIVE";

	protected User() {
	}

	public User(UUID employeeId, String phone, String passwordHash) {
		this.employeeId = employeeId;
		this.phone = phone;
		this.passwordHash = passwordHash;
	}

	public void changePasswordHash(String passwordHash) {
		this.passwordHash = passwordHash;
	}

	public UUID getEmployeeId() {
		return employeeId;
	}

	public void changeEmployeeId(UUID employeeId) {
		this.employeeId = employeeId;
	}

	public String getPhone() {
		return phone;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public String getStatus() {
		return status;
	}

	public boolean isActive() {
		return "ACTIVE".equals(status);
	}

	public void changeStatus(String status) {
		if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) throw new IllegalArgumentException("Trạng thái user không hợp lệ");
		this.status = status;
	}
}
