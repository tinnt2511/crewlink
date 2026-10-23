package vn.crewlink.roster.internal;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.roster.EmployeeSkillsChanged;
import vn.crewlink.roster.LineChanged;
import vn.crewlink.roster.RosterPermissions;
import vn.crewlink.roster.ShiftSlotChanged;
import vn.crewlink.roster.SkillChanged;
import vn.crewlink.roster.SwapWantChanged;

/**
 * Ghi PostgreSQL rồi phát domain event trong cùng transaction (outbox); Neo4j chỉ nhận qua projector,
 * nên mất kết nối Neo4j không làm hỏng luồng ghi ở đây.
 */
@Service
class RosterService {
	private final SkillRepository skills;
	private final ProductionLineRepository lines;
	private final EmployeeSkillProfileRepository profiles;
	private final RosterSlotRepository slots;
	private final SwapWantRepository wants;
	private final EmployeeQuery employees;
	private final RosterAccess access;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	RosterService(SkillRepository skills, ProductionLineRepository lines, EmployeeSkillProfileRepository profiles,
			RosterSlotRepository slots, SwapWantRepository wants, EmployeeQuery employees, RosterAccess access,
			AuditTrail audit, ApplicationEventPublisher events) {
		this.skills = skills; this.lines = lines; this.profiles = profiles; this.slots = slots; this.wants = wants;
		this.employees = employees; this.access = access; this.audit = audit; this.events = events;
	}

	@Transactional
	SkillView addSkill(UUID tenantId, SkillRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		Skill saved = skills.saveAndFlush(new Skill(tenantId, request.code(), request.name()));
		audit.record(tenantId, AuditEntityTypes.ROSTER_SKILL, saved.getId(), AuditActions.CREATED, Set.of("code", "name"));
		events.publishEvent(new SkillChanged(tenantId, saved.getId(), saved.getCode(), saved.getName(), Instant.now()));
		return new SkillView(saved.getId(), tenantId, saved.getCode(), saved.getName());
	}

	@Transactional(readOnly = true)
	List<SkillView> skills(UUID tenantId) {
		access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		return skills.findByTenantIdOrderByCode(tenantId).stream()
				.map(s -> new SkillView(s.getId(), tenantId, s.getCode(), s.getName())).toList();
	}

	@Transactional
	LineView addLine(UUID tenantId, LineRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		Map<UUID, Integer> required = new HashMap<>();
		if (request.requirements() != null)
			for (RequirementRequest r : request.requirements()) {
				if (required.put(r.skillId(), r.minLevel()) != null) throw new IllegalArgumentException("Kỹ năng bị lặp: " + r.skillId());
			}
		requireSkills(tenantId, required.keySet());
		ProductionLine saved = lines.saveAndFlush(new ProductionLine(tenantId, request.code(), request.name(), required));
		audit.record(tenantId, AuditEntityTypes.ROSTER_LINE, saved.getId(), AuditActions.CREATED, Set.of("code", "name", "requirements"));
		events.publishEvent(new LineChanged(tenantId, saved.getId(), saved.getCode(), saved.getName(),
				required.entrySet().stream().map(e -> new LineChanged.Requirement(e.getKey(), e.getValue())).toList(), Instant.now()));
		return new LineView(saved.getId(), tenantId, saved.getCode(), saved.getName(), required);
	}

	@Transactional(readOnly = true)
	List<LineView> lines(UUID tenantId) {
		access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		return lines.findByTenantIdOrderByCode(tenantId).stream()
				.map(l -> new LineView(l.getId(), tenantId, l.getCode(), l.getName(), Map.copyOf(l.getRequirements()))).toList();
	}

	@Transactional
	EmployeeSkillsView setEmployeeSkills(UUID tenantId, UUID employeeId, EmployeeSkillsRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		requireEmployees(tenantId, Set.of(employeeId));
		requireSkills(tenantId, request.levels().keySet());
		EmployeeSkillProfile profile = profiles.findByEmployeeId(employeeId).orElseGet(() -> new EmployeeSkillProfile(tenantId, employeeId));
		profile.replaceLevels(request.levels());
		profiles.saveAndFlush(profile);
		audit.record(tenantId, AuditEntityTypes.ROSTER_SKILL_PROFILE, employeeId, AuditActions.UPDATED, Set.of("levels"));
		events.publishEvent(new EmployeeSkillsChanged(tenantId, employeeId, Map.copyOf(request.levels()), Instant.now()));
		return new EmployeeSkillsView(employeeId, Map.copyOf(request.levels()));
	}

	@Transactional
	SlotView addSlot(UUID tenantId, SlotRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		if (!request.endAt().isAfter(request.startAt())) throw new IllegalArgumentException("Giờ kết thúc phải sau giờ bắt đầu");
		lines.findByIdAndTenantId(request.lineId(), tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy dây chuyền: " + request.lineId()));
		Set<UUID> members = request.memberIds() == null ? Set.of() : request.memberIds();
		requireEmployees(tenantId, members);
		RosterSlot created = new RosterSlot(tenantId, request.lineId(), request.workDate(), request.startAt(), request.endAt(), members);
		if (request.minMembers() != null) created.setMinMembers(request.minMembers());
		RosterSlot saved = slots.saveAndFlush(created);
		audit.record(tenantId, AuditEntityTypes.ROSTER_SLOT, saved.getId(), AuditActions.CREATED, Set.of("lineId", "workDate", "members", "minMembers"));
		publish(saved);
		return view(saved);
	}

	@Transactional
	SlotView setSlotMembers(UUID tenantId, UUID slotId, SlotMembersRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		RosterSlot slot = slot(tenantId, slotId);
		requireEmployees(tenantId, request.memberIds());
		slot.replaceMembers(request.memberIds());
		slots.saveAndFlush(slot);
		audit.record(tenantId, AuditEntityTypes.ROSTER_SLOT, slotId, AuditActions.UPDATED, Set.of("members"));
		publish(slot);
		return view(slot);
	}

	@Transactional
	SlotView setMinMembers(UUID tenantId, UUID slotId, MinMembersRequest request) {
		access.requireCompany(RosterPermissions.ROSTER_CONFIGURE, tenantId);
		RosterSlot slot = slot(tenantId, slotId);
		slot.setMinMembers(request.minMembers());
		slots.saveAndFlush(slot);
		audit.record(tenantId, AuditEntityTypes.ROSTER_SLOT, slotId, AuditActions.UPDATED, Set.of("minMembers"));
		return view(slot);
	}

	@Transactional(readOnly = true)
	List<SlotView> slots(UUID tenantId, java.time.LocalDate from, java.time.LocalDate to) {
		access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		if (to.isBefore(from) || java.time.temporal.ChronoUnit.DAYS.between(from, to) > 62) throw new IllegalArgumentException("Khoảng ngày tối đa 63 ngày");
		return slots.findByTenantIdAndWorkDateBetweenOrderByStartAt(tenantId, from, to).stream().map(this::view).toList();
	}

	@Transactional
	SwapWantView addSwapWant(UUID tenantId, SwapWantRequest request) {
		access.requireEmployee(RosterPermissions.ROSTER_SWAP, tenantId, request.employeeId());
		RosterSlot slot = slot(tenantId, request.slotId());
		if (slot.getMembers().contains(request.employeeId())) throw new BusinessConflictException("Nhân viên đã thuộc ô ca này");
		if (wants.existsByEmployeeIdAndSlotId(request.employeeId(), request.slotId())) throw new BusinessConflictException("Đã có nguyện vọng đổi ca này");
		SwapWant saved = wants.saveAndFlush(new SwapWant(tenantId, request.employeeId(), request.slotId()));
		audit.record(tenantId, AuditEntityTypes.ROSTER_SWAP_WANT, saved.getId(), AuditActions.CREATED, Set.of("employeeId", "slotId"));
		events.publishEvent(new SwapWantChanged(tenantId, request.employeeId(), request.slotId(), slot.getWorkDate(), true, Instant.now()));
		return new SwapWantView(saved.getId(), tenantId, saved.getEmployeeId(), saved.getSlotId());
	}

	@Transactional
	void removeSwapWant(UUID tenantId, UUID id) {
		SwapWant want = wants.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy nguyện vọng đổi ca: " + id));
		access.requireEmployee(RosterPermissions.ROSTER_SWAP, tenantId, want.getEmployeeId());
		RosterSlot slot = slot(tenantId, want.getSlotId());
		wants.delete(want);
		audit.record(tenantId, AuditEntityTypes.ROSTER_SWAP_WANT, id, AuditActions.DELETED, Set.of("employeeId", "slotId"));
		events.publishEvent(new SwapWantChanged(tenantId, want.getEmployeeId(), want.getSlotId(), slot.getWorkDate(), false, Instant.now()));
	}

	private void publish(RosterSlot slot) {
		events.publishEvent(new ShiftSlotChanged(slot.getTenantId(), slot.getId(), slot.getLineId(), slot.getWorkDate(),
				slot.getStartAt(), slot.getEndAt(), Set.copyOf(slot.getMembers()), Instant.now()));
	}
	private SlotView view(RosterSlot s) {
		return new SlotView(s.getId(), s.getTenantId(), s.getLineId(), s.getWorkDate(), s.getStartAt(), s.getEndAt(), Set.copyOf(s.getMembers()), s.getMinMembers());
	}
	private RosterSlot slot(UUID tenantId, UUID id) {
		return slots.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy ô ca: " + id));
	}
	private void requireSkills(UUID tenantId, Set<UUID> ids) {
		if (ids.isEmpty()) return;
		if (skills.findByTenantIdAndIdIn(tenantId, ids).size() != ids.size()) throw new NoSuchElementException("Có kỹ năng không tồn tại trong công ty");
	}
	private void requireEmployees(UUID tenantId, Set<UUID> ids) {
		if (ids.isEmpty()) return;
		var found = employees.summaries(new HashSet<>(ids));
		if (found.size() != ids.size()) throw new NoSuchElementException("Có nhân viên không tồn tại");
		if (found.stream().anyMatch(e -> !e.tenantId().equals(tenantId))) throw new org.springframework.security.access.AccessDeniedException("Nhân viên thuộc tenant khác");
	}
}
