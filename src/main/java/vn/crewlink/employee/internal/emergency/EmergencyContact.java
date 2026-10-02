package vn.crewlink.employee.internal.emergency;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "employee_emergency_contacts")
class EmergencyContact extends BaseEntity {
	@Column(name = "employee_id", nullable = false, updatable = false)
	private UUID employeeId;
	@Column(name = "full_name", nullable = false)
	private String fullName;
	@Column(nullable = false, length = 100)
	private String relationship;
	@Column(nullable = false, length = 30)
	private String phone;
	@Column(name = "alternate_phone", length = 30)
	private String alternatePhone;
	@Column(length = 500)
	private String notes;
	@Column(name = "is_primary", nullable = false)
	private boolean primary;
	@Column(name = "archived_at")
	private Instant archivedAt;

	protected EmergencyContact() {}
	EmergencyContact(UUID employeeId, EmergencyContactRequest request, boolean primary) {
		this.employeeId = employeeId;
		this.primary = primary;
		update(request);
	}
	void update(EmergencyContactRequest request) {
		fullName = request.fullName().trim();
		relationship = request.relationship().trim();
		phone = request.phone().trim();
		alternatePhone = request.alternatePhone() == null || request.alternatePhone().isBlank() ? null : request.alternatePhone().trim();
		notes = request.notes() == null || request.notes().isBlank() ? null : request.notes().trim();
	}
	void setPrimary(boolean primary) { this.primary = primary; }
	void archive() { archivedAt = Instant.now(); }
	public UUID getEmployeeId() { return employeeId; }
	public String getFullName() { return fullName; }
	public String getRelationship() { return relationship; }
	public String getPhone() { return phone; }
	public String getAlternatePhone() { return alternatePhone; }
	public String getNotes() { return notes; }
	public boolean isPrimary() { return primary; }
	public Instant getArchivedAt() { return archivedAt; }
}
