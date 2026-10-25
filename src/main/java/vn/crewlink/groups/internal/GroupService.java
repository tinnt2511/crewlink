package vn.crewlink.groups.internal;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.groups.GroupDeleted;
import vn.crewlink.groups.GroupMembershipChanged;
import vn.crewlink.groups.GroupPermissions;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

@Service
class GroupService {
	private static final Set<String> TYPES = Set.of("DEPARTMENT", "PROJECT", "INTEREST");
	private static final Set<String> VISIBILITIES = Set.of("PUBLIC", "PRIVATE");
	private static final Set<String> ROLES = Set.of("OWNER", "ADMIN", "MEMBER");
	private static final Set<String> MANAGERS = Set.of("OWNER", "ADMIN");
	private static final Set<String> OWNER = Set.of("OWNER");
	private static final String AUDIT_TYPE = "EMPLOYEE_GROUP";
	/** Cây nhóm tối đa 5 cấp (gốc là cấp 1), đủ cho công ty → khối → phòng → tổ → dự án. */
	static final int MAX_DEPTH = 5;

	private final EmployeeGroupRepository groups;
	private final GroupMemberRepository members;
	private final GroupMemberRoleHistoryRepository history;
	private final GroupJoinRequestRepository requests;
	private final GroupAccess access;
	private final GroupMapper mapper;
	private final EmployeeQuery employees;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	private final JdbcTemplate jdbc;
	private final UserDirectory users;
	private final NotificationService notifications;

	GroupService(EmployeeGroupRepository groups, GroupMemberRepository members, GroupMemberRoleHistoryRepository history,
			GroupJoinRequestRepository requests, GroupAccess access, GroupMapper mapper, EmployeeQuery employees,
			AuditTrail audit, ApplicationEventPublisher events, JdbcTemplate jdbc, UserDirectory users, NotificationService notifications) {
		this.groups = groups; this.members = members; this.history = history; this.requests = requests;
		this.access = access; this.mapper = mapper; this.employees = employees; this.audit = audit; this.events = events;
		this.jdbc = jdbc; this.users = users; this.notifications = notifications;
	}

	@Transactional
	GroupView create(UUID tenantId, CreateGroupRequest input) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_CREATE, tenantId);
		if (!TYPES.contains(input.type()) || !VISIBILITIES.contains(input.visibility()))
			throw new IllegalArgumentException("Loại nhóm hoặc chế độ hiển thị không hợp lệ");
		if (input.parentId() != null) {
			lockTree(tenantId); // trước khi đọc nhóm cha, để không gắn vào nhóm vừa bị xoá ở transaction khác
			requireGroup(tenantId, input.parentId());
			// Gắn nhóm con vào nhóm của người khác phải được nhóm cha đồng ý: chỉ người quản lý nhóm cha mới làm được.
			access.requireRole(input.parentId(), actor, MANAGERS);
			if (level(activeTree(tenantId), input.parentId()) + 1 > MAX_DEPTH)
				throw new IllegalArgumentException("Cây nhóm tối đa " + MAX_DEPTH + " cấp");
		}
		EmployeeGroup group = groups.save(new EmployeeGroup(tenantId, input.name().strip(), input.description(),
				input.type(), input.visibility(), input.parentId(), actor));
		// Người tạo luôn là chủ nhóm đầu tiên, để nhóm không bao giờ ở trạng thái không có ai quản lý.
		addMember(tenantId, group.getId(), actor, "OWNER", actor, Instant.now());
		audit.record(tenantId, AUDIT_TYPE, group.getId(), AuditActions.CREATED, Set.of("name", "type", "visibility"));
		return mapper.toView(group);
	}

	@Transactional(readOnly = true)
	List<GroupView> search(UUID tenantId, String query) {
		access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		String text = query == null ? "" : query.strip();
		return groups.findByTenantIdAndDeletedAtIsNullAndNameContainingIgnoreCaseOrderByName(tenantId, text)
				.stream().map(mapper::toView).toList();
	}

	@Transactional(readOnly = true)
	List<GroupView> mine(UUID tenantId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		var ids = members.findByTenantIdAndEmployeeId(tenantId, actor).stream().map(GroupMember::getGroupId).toList();
		if (ids.isEmpty()) return List.of();
		return groups.findByTenantIdAndDeletedAtIsNullAndIdInOrderByName(tenantId, ids).stream().map(mapper::toView).toList();
	}

	@Transactional(readOnly = true)
	GroupView get(UUID tenantId, UUID groupId) {
		access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		return mapper.toView(requireGroup(tenantId, groupId));
	}

	@Transactional
	GroupView update(UUID tenantId, UUID groupId, UpdateGroupRequest input) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, MANAGERS);
		if (input.visibility() != null && !VISIBILITIES.contains(input.visibility()))
			throw new IllegalArgumentException("Chế độ hiển thị không hợp lệ");
		if (input.name() != null && input.name().isBlank())
			throw new IllegalArgumentException("Tên nhóm không được để trống");
		group.update(input.name() == null ? null : input.name().strip(), input.description(), input.visibility());
		audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.UPDATED, Set.of("name", "description", "visibility"));
		return mapper.toView(group);
	}

	@Transactional
	void delete(UUID tenantId, UUID groupId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		lockTree(tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, OWNER);
		long children = groups.countByTenantIdAndParentIdAndDeletedAtIsNull(tenantId, groupId);
		if (children > 0)
			throw new BusinessConflictException("Nhóm còn " + children + " nhóm con: hãy chuyển hoặc xoá nhóm con trước");
		Instant now = Instant.now();
		group.softDelete(now);
		audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.DELETED, Set.of("deletedAt"));
		events.publishEvent(new GroupDeleted(tenantId, groupId, now));
	}

	/** Mọi nhóm còn hoạt động dạng phẳng kèm {@code parentId}; frontend tự dựng cây. Nhóm có cha đã xoá được coi là gốc. */
	@Transactional(readOnly = true)
	List<GroupTreeView> tree(UUID tenantId) {
		access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		Map<UUID, EmployeeGroup> all = activeTree(tenantId);
		Map<UUID, Long> counts = new HashMap<>();
		for (Object[] row : members.countByGroup(tenantId)) counts.put((UUID) row[0], ((Number) row[1]).longValue());
		return all.values().stream().sorted(java.util.Comparator.comparing(EmployeeGroup::getName, String.CASE_INSENSITIVE_ORDER))
				.map(g -> new GroupTreeView(g.getId(), g.getName(), g.getType(), g.getVisibility(),
						all.containsKey(g.getParentId()) ? g.getParentId() : null, counts.getOrDefault(g.getId(), 0L)))
				.toList();
	}

	/**
	 * Chuyển nhóm sang nhóm cha khác hoặc lên gốc. Người gọi phải quản lý nhóm đang chuyển và (nếu có) nhóm cha mới.
	 * Từ chối khi chuyển vào chính nó hoặc nhóm con của nó (tạo vòng) hoặc khi cây vượt {@value #MAX_DEPTH} cấp.
	 */
	@Transactional
	GroupView move(UUID tenantId, UUID groupId, UUID parentId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		// Hai lần chuyển đồng thời (A vào B, B vào A) mỗi bên đều hợp lệ riêng lẻ nhưng cùng nhau tạo vòng: khoá cây theo tenant
		// trước khi đọc bất kỳ nhóm nào.
		lockTree(tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, MANAGERS);
		if (parentId != null) {
			requireGroup(tenantId, parentId);
			access.requireRole(parentId, actor, MANAGERS);
		}
		if (Objects.equals(group.getParentId(), parentId)) return mapper.toView(group);
		if (parentId != null) {
			Map<UUID, EmployeeGroup> all = activeTree(tenantId);
			Map<UUID, List<UUID>> children = children(all);
			if (parentId.equals(groupId) || descendants(children, groupId).contains(parentId))
				throw new IllegalArgumentException("Không thể chuyển nhóm vào chính nó hoặc nhóm con của nó");
			if (level(all, parentId) + height(children, groupId) > MAX_DEPTH)
				throw new IllegalArgumentException("Cây nhóm tối đa " + MAX_DEPTH + " cấp");
		}
		group.moveTo(parentId);
		audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.UPDATED, Set.of("parentId"));
		return mapper.toView(group);
	}

	@Transactional
	JoinResult join(UUID tenantId, UUID groupId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		if (members.findByGroupIdAndEmployeeId(groupId, actor).isPresent())
			throw new BusinessConflictException("Bạn đã là thành viên của nhóm");
		if (!group.isPrivate()) {
			addMember(tenantId, groupId, actor, "MEMBER", actor, Instant.now());
			return new JoinResult(true, null);
		}
		if (requests.existsByGroupIdAndEmployeeIdAndStatus(groupId, actor, "PENDING"))
			throw new BusinessConflictException("Yêu cầu tham gia đang chờ duyệt");
		GroupJoinRequest saved = requests.save(new GroupJoinRequest(tenantId, groupId, actor));
		// Báo người duyệt được (chủ nhóm, quản trị nhóm) để yêu cầu không nằm im.
		List<UUID> managers = members.findByGroupIdOrderByCreatedAt(groupId).stream().filter(m -> MANAGERS.contains(m.getRole()))
				.map(GroupMember::getEmployeeId).toList();
		notifyEmployees(tenantId, managers, "GROUP_JOIN_REQUESTED", Map.of("group", group.getName(), "name", employees.summary(actor).fullName()),
				groupId, "group:request:" + saved.getId() + ":");
		return new JoinResult(false, saved.getId());
	}

	@Transactional(readOnly = true)
	MyMembershipView myMembership(UUID tenantId, UUID groupId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		requireGroup(tenantId, groupId);
		String role = members.findByGroupIdAndEmployeeId(groupId, actor).map(GroupMember::getRole).orElse(null);
		UUID pending = requests.findByGroupIdAndEmployeeIdAndStatus(groupId, actor, "PENDING").map(GroupJoinRequest::getId).orElse(null);
		return new MyMembershipView(role, pending);
	}

	@Transactional
	GroupMemberView addMemberDirectly(UUID tenantId, UUID groupId, UUID employeeId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, MANAGERS);
		var employee = employees.summary(employeeId);
		if (!employee.tenantId().equals(tenantId)) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
		if (!"ACTIVE".equals(employee.status())) throw new BusinessConflictException("Nhân viên không còn hoạt động");
		if (members.findByGroupIdAndEmployeeId(groupId, employeeId).isPresent())
			throw new BusinessConflictException("Nhân viên đã là thành viên của nhóm");
		Instant now = Instant.now();
		// Thêm trực tiếp người đang chờ duyệt thì coi như duyệt luôn, để không còn yêu cầu treo.
		requests.findByGroupIdAndEmployeeIdAndStatus(groupId, employeeId, "PENDING").ifPresent(r -> r.decide(true, actor, now));
		addMember(tenantId, groupId, employeeId, "MEMBER", actor, now);
		audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.UPDATED, Set.of("members"));
		// Mỗi lần được thêm là một thông báo riêng (rời nhóm rồi được thêm lại vẫn được báo), nên khoá gồm cả thời điểm.
		notifyEmployees(tenantId, List.of(employeeId), "GROUP_MEMBER_ADDED", Map.of("group", group.getName(), "by", employees.summary(actor).fullName()),
				groupId, "group:added:" + groupId + ":" + employeeId + ":" + now.toEpochMilli() + ":");
		return new GroupMemberView(employeeId, employee.fullName(), "MEMBER", now);
	}

	@Transactional(readOnly = true)
	List<JoinRequestView> pendingRequests(UUID tenantId, UUID groupId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, MANAGERS);
		return requests.findByGroupIdAndStatusOrderByCreatedAt(groupId, "PENDING").stream().map(mapper::toView).toList();
	}

	@Transactional
	JoinRequestView review(UUID tenantId, UUID groupId, UUID requestId, boolean approve) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, MANAGERS);
		GroupJoinRequest request = requests.findByIdAndGroupId(requestId, groupId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu tham gia"));
		if (!request.isPending()) throw new BusinessConflictException("Yêu cầu đã được xử lý");
		Instant now = Instant.now();
		request.decide(approve, actor, now);
		if (approve) addMember(tenantId, groupId, request.getEmployeeId(), "MEMBER", actor, now);
		notifyEmployees(tenantId, List.of(request.getEmployeeId()), approve ? "GROUP_REQUEST_APPROVED" : "GROUP_REQUEST_REJECTED",
				Map.of("group", requireGroup(tenantId, groupId).getName()), groupId, "group:decision:" + requestId + ":");
		return mapper.toView(request);
	}

	@Transactional(readOnly = true)
	List<GroupMemberView> members(UUID tenantId, UUID groupId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_READ, tenantId);
		EmployeeGroup group = requireGroup(tenantId, groupId);
		// Nhóm riêng tư chỉ lộ danh sách thành viên cho chính thành viên.
		if (group.isPrivate()) access.requireRole(groupId, actor, ROLES);
		List<GroupMember> list = members.findByGroupIdOrderByCreatedAt(groupId);
		Map<UUID, String> names = employees.summaries(list.stream().map(GroupMember::getEmployeeId).toList()).stream()
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, EmployeeQuery.Summary::fullName, (a, b) -> a));
		return list.stream().map(m -> new GroupMemberView(m.getEmployeeId(), names.get(m.getEmployeeId()),
				m.getRole(), m.getCreatedAt())).toList();
	}

	@Transactional
	GroupMemberView changeRole(UUID tenantId, UUID groupId, UUID employeeId, String role) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		requireGroup(tenantId, groupId);
		access.requireRole(groupId, actor, OWNER);
		if (!ROLES.contains(role)) throw new IllegalArgumentException("Vai trò không hợp lệ");
		GroupMember member = members.findByGroupIdAndEmployeeId(groupId, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Nhân viên không phải thành viên của nhóm"));
		if (!member.getRole().equals(role)) {
			if (member.getRole().equals("OWNER") && members.countByGroupIdAndRole(groupId, "OWNER") <= 1)
				throw new BusinessConflictException("Nhóm phải còn ít nhất một chủ nhóm");
			Instant now = Instant.now();
			member.changeRole(role);
			closeHistory(groupId, employeeId, now);
			history.save(new GroupMemberRoleHistory(tenantId, groupId, employeeId, role, now, actor));
			audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.UPDATED, Set.of("memberRole"));
			events.publishEvent(new GroupMembershipChanged(tenantId, groupId, employeeId, role, now));
		}
		return new GroupMemberView(employeeId, employees.summary(employeeId).fullName(), member.getRole(), member.getCreatedAt());
	}

	@Transactional
	void removeMember(UUID tenantId, UUID groupId, UUID employeeId) {
		UUID actor = access.ownEmployee(GroupPermissions.GROUP_JOIN, tenantId);
		requireGroup(tenantId, groupId);
		boolean leaving = employeeId.equals(actor);
		String actorRole = leaving ? null : access.requireRole(groupId, actor, MANAGERS);
		GroupMember member = members.findByGroupIdAndEmployeeId(groupId, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Nhân viên không phải thành viên của nhóm"));
		if (member.getRole().equals("OWNER")) {
			if (!leaving && !"OWNER".equals(actorRole))
				throw new org.springframework.security.access.AccessDeniedException("Chỉ chủ nhóm mới xoá được chủ nhóm khác");
			if (members.countByGroupIdAndRole(groupId, "OWNER") <= 1)
				throw new BusinessConflictException("Nhóm phải còn ít nhất một chủ nhóm");
		}
		Instant now = Instant.now();
		members.delete(member);
		closeHistory(groupId, employeeId, now);
		audit.record(tenantId, AUDIT_TYPE, groupId, AuditActions.UPDATED, Set.of("members"));
		events.publishEvent(new GroupMembershipChanged(tenantId, groupId, employeeId, null, now));
	}

	private void addMember(UUID tenantId, UUID groupId, UUID employeeId, String role, UUID actor, Instant at) {
		members.save(new GroupMember(tenantId, groupId, employeeId, role));
		history.save(new GroupMemberRoleHistory(tenantId, groupId, employeeId, role, at, actor));
		events.publishEvent(new GroupMembershipChanged(tenantId, groupId, employeeId, role, at));
	}

	/** Flush bản ghi đóng trước khi insert bản mới, nếu không Hibernate insert trước và exclusion constraint báo chồng lấn. */
	private void closeHistory(UUID groupId, UUID employeeId, Instant at) {
		history.findByGroupIdAndEmployeeIdAndEffectiveToIsNull(groupId, employeeId).ifPresent(open -> {
			open.closeAt(at);
			history.saveAndFlush(open);
		});
	}

	// ---------- Thông báo ----------

	/** Gửi theo tài khoản gắn với nhân viên; người chưa có tài khoản bị bỏ qua. Bấm thông báo mở đúng nhóm. */
	private void notifyEmployees(UUID tenantId, List<UUID> employeeIds, String template, Map<String, String> params, UUID groupId, String keyPrefix) {
		if (employeeIds.isEmpty()) return;
		for (UUID userId : users.usersOfEmployees(employeeIds).values())
			notifications.notify(new NotificationCommand(tenantId, userId, template, params, Map.of("path", "/groups?group=" + groupId), null,
					keyPrefix + userId, null));
	}

	// ---------- Cây nhóm ----------

	private Map<UUID, EmployeeGroup> activeTree(UUID tenantId) {
		Map<UUID, EmployeeGroup> all = new HashMap<>();
		for (EmployeeGroup g : groups.findByTenantIdAndDeletedAtIsNullOrderByName(tenantId)) all.put(g.getId(), g);
		return all;
	}

	private static Map<UUID, List<UUID>> children(Map<UUID, EmployeeGroup> all) {
		Map<UUID, List<UUID>> result = new HashMap<>();
		for (EmployeeGroup g : all.values())
			if (g.getParentId() != null && all.containsKey(g.getParentId()))
				result.computeIfAbsent(g.getParentId(), k -> new ArrayList<>()).add(g.getId());
		return result;
	}

	/** Cấp của nhóm trong cây (gốc = 1). Dừng ở nhóm cha đã xoá; {@code seen} chặn vòng nếu dữ liệu cũ đã hỏng. */
	static int level(Map<UUID, EmployeeGroup> all, UUID groupId) {
		int level = 0;
		Set<UUID> seen = new HashSet<>();
		for (UUID current = groupId; current != null && all.containsKey(current) && seen.add(current); current = all.get(current).getParentId())
			level++;
		return level;
	}

	/** Số cấp của cây con tính từ nhóm này (nhóm không có con = 1). */
	static int height(Map<UUID, List<UUID>> children, UUID groupId) {
		int height = 0;
		Set<UUID> seen = new HashSet<>();
		List<UUID> layer = List.of(groupId);
		while (!layer.isEmpty()) {
			height++;
			List<UUID> next = new ArrayList<>();
			for (UUID id : layer) if (seen.add(id)) next.addAll(children.getOrDefault(id, List.of()));
			layer = next;
		}
		return height;
	}

	static Set<UUID> descendants(Map<UUID, List<UUID>> children, UUID groupId) {
		Set<UUID> result = new HashSet<>();
		ArrayDeque<UUID> queue = new ArrayDeque<>(children.getOrDefault(groupId, List.of()));
		while (!queue.isEmpty()) {
			UUID id = queue.poll();
			if (result.add(id)) queue.addAll(children.getOrDefault(id, List.of()));
		}
		return result;
	}

	private void lockTree(UUID tenantId) {
		jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", (RowCallbackHandler) rs -> { }, "groups:tree:" + tenantId);
	}

	private EmployeeGroup requireGroup(UUID tenantId, UUID groupId) {
		return groups.findByIdAndTenantIdAndDeletedAtIsNull(groupId, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm"));
	}
}
