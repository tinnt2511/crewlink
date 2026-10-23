package vn.crewlink.roster.internal;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.roster.RosterPermissions;
import vn.crewlink.roster.RosterQuery;

/** Kỹ năng tối thiểu theo vị trí (do HR khai báo) và đọc cấp kỹ năng hiện tại của nhân viên; nền cho gợi ý điều động ở module graph. */
@Service
class PositionRequirementService {
	private final JdbcTemplate jdbc;
	private final RosterQuery query;
	private final EmployeeQuery employees;
	private final SkillRepository skills;
	private final EmployeeSkillProfileRepository profiles;
	private final RosterAccess access;
	private final AuditTrail audit;
	PositionRequirementService(JdbcTemplate jdbc, RosterQuery query, EmployeeQuery employees, SkillRepository skills, EmployeeSkillProfileRepository profiles, RosterAccess access, AuditTrail audit) {
		this.jdbc = jdbc; this.query = query; this.employees = employees; this.skills = skills; this.profiles = profiles; this.access = access; this.audit = audit;
	}

	@Transactional(readOnly = true)
	List<RosterQuery.PositionRequirement> get(UUID tenantId, UUID positionId) {
		access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		requirePosition(tenantId, positionId);
		return query.positionRequirements(tenantId, positionId);
	}

	/** Thay toàn bộ yêu cầu của vị trí; danh sách rỗng nghĩa là bỏ yêu cầu. */
	@Transactional
	List<RosterQuery.PositionRequirement> replace(UUID tenantId, UUID positionId, Map<UUID, Integer> minLevels) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		requirePosition(tenantId, positionId);
		Set<UUID> ids = new HashSet<>(minLevels.keySet());
		if (!ids.isEmpty() && skills.findByTenantIdAndIdIn(tenantId, ids).size() != ids.size()) throw new NoSuchElementException("Có kỹ năng không tồn tại trong công ty");
		for (int level : minLevels.values()) if (level < 1 || level > 5) throw new IllegalArgumentException("Cấp kỹ năng phải từ 1 đến 5");
		jdbc.update("DELETE FROM roster_position_requirements WHERE tenant_id = ? AND position_id = ?", tenantId, positionId);
		minLevels.forEach((skillId, level) -> jdbc.update("INSERT INTO roster_position_requirements (position_id, skill_id, tenant_id, min_level) VALUES (?, ?, ?, ?)", positionId, skillId, tenantId, level));
		audit.record(tenantId, AuditEntityTypes.ROSTER_POSITION_REQUIREMENT, positionId, AuditActions.UPDATED, Set.of("requirements"));
		return query.positionRequirements(tenantId, positionId);
	}

	/** Cấp kỹ năng hiện tại của một nhân viên (trước đây chỉ ghi được, không đọc được). */
	@Transactional(readOnly = true)
	EmployeeSkillsView employeeSkills(UUID tenantId, UUID employeeId) {
		access.requireEmployee(RosterPermissions.ROSTER_READ, tenantId, employeeId);
		return new EmployeeSkillsView(employeeId, profiles.findByEmployeeId(employeeId).map(p -> Map.copyOf(p.getLevels())).orElse(Map.of()));
	}

	private void requirePosition(UUID tenantId, UUID positionId) {
		if (employees.position(positionId).filter(p -> tenantId.equals(p.tenantId())).isEmpty()) throw new NoSuchElementException("Không tìm thấy vị trí trong công ty");
	}
}
