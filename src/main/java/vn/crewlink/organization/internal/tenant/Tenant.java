package vn.crewlink.organization.internal.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Pháp nhân (công ty/chi nhánh hạch toán riêng) — gốc của cây tổ chức. */
@Entity
@Table(name = "tenants")
public class Tenant extends BaseEntity {

	@Column(nullable = false, unique = true, length = 50)
	private String code;

	@Column(nullable = false)
	private String name;

	protected Tenant() {
	}

	public Tenant(String code, String name) {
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
