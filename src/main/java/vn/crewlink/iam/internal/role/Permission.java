package vn.crewlink.iam.internal.role;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Quyền hạn nguyên tử (ví dụ: {@code EMPLOYEE_ASSIGNMENT_WRITE}). */
@Entity
@Table(name = "permissions")
public class Permission extends BaseEntity {

	@Column(nullable = false, unique = true, length = 100)
	private String code;

	@Column(nullable = false)
	private String name;

	protected Permission() {
	}

	public Permission(String code, String name) {
		this.code = code;
		this.name = name;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}
}
