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

	@Column(name = "tax_code", length = 30)
	private String taxCode;
	@Column(length = 500)
	private String address;
	@Column(name = "legal_representative")
	private String legalRepresentative;

	public String getTaxCode() { return taxCode; }
	public String getAddress() { return address; }
	public String getLegalRepresentative() { return legalRepresentative; }

	void legalDetails(String taxCode, String address, String legalRepresentative) {
		this.taxCode = taxCode; this.address = address; this.legalRepresentative = legalRepresentative;
	}

	protected Tenant() {
	}

	public Tenant(String code, String name) {
		this.code = code;
		this.name = name;
	}

	void rename(String name) {
		this.name = name;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}
}
