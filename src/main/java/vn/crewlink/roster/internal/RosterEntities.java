package vn.crewlink.roster.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "roster_skills")
class Skill extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 80) private String code;
	@Column(nullable = false) private String name;
	protected Skill() {}
	Skill(UUID tenantId, String code, String name) { this.tenantId = tenantId; this.code = code; this.name = name; }
	UUID getTenantId() { return tenantId; }
	String getCode() { return code; }
	String getName() { return name; }
}

@Entity
@Table(name = "roster_lines")
class ProductionLine extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 80) private String code;
	@Column(nullable = false) private String name;
	@ElementCollection
	@CollectionTable(name = "roster_line_requirements", joinColumns = @JoinColumn(name = "line_id"))
	@MapKeyColumn(name = "skill_id")
	@Column(name = "min_level")
	private Map<UUID, Integer> requirements = new HashMap<>();
	protected ProductionLine() {}
	ProductionLine(UUID tenantId, String code, String name, Map<UUID, Integer> requirements) {
		this.tenantId = tenantId; this.code = code; this.name = name; this.requirements = new HashMap<>(requirements);
	}
	UUID getTenantId() { return tenantId; }
	String getCode() { return code; }
	String getName() { return name; }
	Map<UUID, Integer> getRequirements() { return requirements; }
}

@Entity
@Table(name = "roster_employee_skill_profiles")
class EmployeeSkillProfile extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@ElementCollection
	@CollectionTable(name = "roster_employee_skills", joinColumns = @JoinColumn(name = "profile_id"))
	@MapKeyColumn(name = "skill_id")
	@Column(name = "level")
	private Map<UUID, Integer> levels = new HashMap<>();
	protected EmployeeSkillProfile() {}
	EmployeeSkillProfile(UUID tenantId, UUID employeeId) { this.tenantId = tenantId; this.employeeId = employeeId; }
	UUID getTenantId() { return tenantId; }
	UUID getEmployeeId() { return employeeId; }
	Map<UUID, Integer> getLevels() { return levels; }
	void replaceLevels(Map<UUID, Integer> next) { levels.clear(); levels.putAll(next); }
}

@Entity
@Table(name = "roster_slots")
class RosterSlot extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "line_id", nullable = false) private UUID lineId;
	@Column(name = "work_date", nullable = false) private LocalDate workDate;
	@Column(name = "start_at", nullable = false) private Instant startAt;
	@Column(name = "end_at", nullable = false) private Instant endAt;
	@ElementCollection
	@CollectionTable(name = "roster_slot_members", joinColumns = @JoinColumn(name = "slot_id"))
	@Column(name = "employee_id")
	private Set<UUID> members = new HashSet<>();
	@Column(name = "min_members", nullable = false) private int minMembers;
	protected RosterSlot() {}
	RosterSlot(UUID tenantId, UUID lineId, LocalDate workDate, Instant startAt, Instant endAt, Set<UUID> members) {
		this.tenantId = tenantId; this.lineId = lineId; this.workDate = workDate; this.startAt = startAt; this.endAt = endAt;
		this.members = new HashSet<>(members);
	}
	UUID getTenantId() { return tenantId; }
	UUID getLineId() { return lineId; }
	LocalDate getWorkDate() { return workDate; }
	Instant getStartAt() { return startAt; }
	Instant getEndAt() { return endAt; }
	Set<UUID> getMembers() { return members; }
	int getMinMembers() { return minMembers; }
	void setMinMembers(int minMembers) { this.minMembers = minMembers; }
	void replaceMembers(Set<UUID> next) { members.clear(); members.addAll(next); }
}

@Entity
@Table(name = "roster_swap_wants")
class SwapWant extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "slot_id", nullable = false) private UUID slotId;
	protected SwapWant() {}
	SwapWant(UUID tenantId, UUID employeeId, UUID slotId) { this.tenantId = tenantId; this.employeeId = employeeId; this.slotId = slotId; }
	UUID getTenantId() { return tenantId; }
	UUID getEmployeeId() { return employeeId; }
	UUID getSlotId() { return slotId; }
}
