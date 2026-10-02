package vn.crewlink.employee.internal.dependent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Hồ sơ đăng ký người phụ thuộc được giữ lại khi hủy để đối soát dữ liệu thuế. */
@Entity
@Table(name = "employee_dependents")
class EmployeeDependent extends BaseEntity {
	@Column(name = "employee_id", nullable = false, updatable = false)
	private UUID employeeId;

	@Column(name = "full_name", nullable = false)
	private String fullName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private DependentRelationship relationship;

	@Column(name = "birth_date", nullable = false)
	private LocalDate birthDate;

	@Column(name = "identity_number_enc")
	private String identityNumberEnc;

	@Column(name = "tax_code_enc")
	private String taxCodeEnc;

	@Column(name = "deduction_from", nullable = false)
	private LocalDate deductionFrom;

	@Column(name = "deduction_to")
	private LocalDate deductionTo;

	@Column(name = "archived_at")
	private Instant archivedAt;

	protected EmployeeDependent() {
	}

	EmployeeDependent(UUID employeeId, String fullName, DependentRelationship relationship,
			LocalDate birthDate, LocalDate deductionFrom, LocalDate deductionTo) {
		this.employeeId = employeeId;
		update(fullName, relationship, birthDate, deductionFrom, deductionTo);
	}

	void update(String fullName, DependentRelationship relationship, LocalDate birthDate,
			LocalDate deductionFrom, LocalDate deductionTo) {
		this.fullName = fullName;
		this.relationship = relationship;
		this.birthDate = birthDate;
		this.deductionFrom = deductionFrom;
		this.deductionTo = deductionTo;
	}

	void updateIdentity(String identityNumberEnc, String taxCodeEnc, boolean replaceIdentity, boolean replaceTaxCode) {
		if (replaceIdentity) this.identityNumberEnc = identityNumberEnc;
		if (replaceTaxCode) this.taxCodeEnc = taxCodeEnc;
	}

	void archive() { archivedAt = Instant.now(); }

	public UUID getEmployeeId() { return employeeId; }
	public String getFullName() { return fullName; }
	public DependentRelationship getRelationship() { return relationship; }
	public LocalDate getBirthDate() { return birthDate; }
	public String getIdentityNumberEnc() { return identityNumberEnc; }
	public String getTaxCodeEnc() { return taxCodeEnc; }
	public LocalDate getDeductionFrom() { return deductionFrom; }
	public LocalDate getDeductionTo() { return deductionTo; }
	public Instant getArchivedAt() { return archivedAt; }
}
