package vn.crewlink.policy.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.policy.PolicyChanged;
import vn.crewlink.policy.PolicyPermissions;
import vn.crewlink.policy.PolicyTypes;
import vn.crewlink.policy.PolicyTargetTypes;
import vn.crewlink.platform.BusinessConflictException;

/** Ghi Postgres rồi phát {@link PolicyChanged} (trạng thái đầy đủ của chính sách) trong cùng transaction (outbox). */
@Service
class PolicyService {
	private final PolicyRepository policies;
	private final PolicyAssignmentRepository assignments;
	private final PolicyAccess access;
	private final EmployeeQuery employees;
	private final OrganizationQuery organization;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	PolicyService(PolicyRepository policies, PolicyAssignmentRepository assignments, PolicyAccess access, EmployeeQuery employees,
			OrganizationQuery organization, AuditTrail audit, ApplicationEventPublisher events) {
		this.policies = policies; this.assignments = assignments; this.access = access; this.employees = employees;
		this.organization = organization; this.audit = audit; this.events = events;
	}

	/** Chặn khóa lạ (gõ sai tên như weekdayRate) và giá trị không phải số không âm, vì engine lương sẽ bỏ qua khóa sai một cách im lặng. */
	private static void validateValue(String type, Map<String, Object> value) {
		if (value == null) return;
		Set<String> allowed = PolicyTypes.VALUE_KEYS.getOrDefault(type, Set.of());
		for (Map.Entry<String, Object> entry : value.entrySet()) {
			if (!allowed.contains(entry.getKey()))
				throw new IllegalArgumentException("Khóa \"" + entry.getKey() + "\" không hợp lệ cho chính sách " + type
						+ "; khóa hợp lệ: " + String.join(", ", new java.util.TreeSet<>(allowed)));
			if (!(entry.getValue() instanceof Number number) || number.doubleValue() < 0)
				throw new IllegalArgumentException("Giá trị của \"" + entry.getKey() + "\" phải là số không âm");
		}
	}

	@Transactional
	PolicyView create(UUID tenantId, PolicyRequest request) {
		access.requireCompany(PolicyPermissions.POLICY_CONFIGURE, tenantId);
		validateValue(request.type(), request.value());
		Policy saved = policies.saveAndFlush(new Policy(tenantId, request.type(), request.name(), request.value() == null ? Map.of() : request.value()));
		audit.record(tenantId, AuditEntityTypes.POLICY, saved.getId(), AuditActions.CREATED, Set.of("type", "name", "value"));
		publish(saved);
		return view(saved);
	}

	@Transactional(readOnly = true)
	List<PolicyView> list(UUID tenantId, String type) {
		access.requireCompany(PolicyPermissions.POLICY_READ, tenantId);
		return (type == null ? policies.findByTenantIdOrderByTypeAscNameAsc(tenantId) : policies.findByTenantIdAndTypeOrderByName(tenantId, type))
				.stream().map(this::view).toList();
	}

	@Transactional(readOnly = true)
	PolicyView get(UUID tenantId, UUID id) {
		access.requireCompany(PolicyPermissions.POLICY_READ, tenantId);
		return view(policy(tenantId, id));
	}

	@Transactional
	PolicyView assign(UUID tenantId, UUID policyId, AssignmentRequest request) {
		access.requireCompany(PolicyPermissions.POLICY_CONFIGURE, tenantId);
		Policy policy = policy(tenantId, policyId);
		if (request.effectiveTo() != null && !request.effectiveTo().isAfter(request.effectiveFrom()))
			throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
		UUID target = target(tenantId, request);
		try {
			PolicyAssignment saved = assignments.saveAndFlush(new PolicyAssignment(tenantId, policyId, policy.getType(), request.targetType(), target,
					request.effectiveFrom(), request.effectiveTo()));
			audit.record(tenantId, AuditEntityTypes.POLICY_ASSIGNMENT, saved.getId(), AuditActions.CREATED, Set.of("targetType", "targetId", "effectiveFrom", "effectiveTo"));
		}
		catch (org.springframework.dao.DataIntegrityViolationException ex) {
			throw new BusinessConflictException("Đối tượng này đã có chính sách cùng loại hiệu lực trong khoảng ngày đó");
		}
		publish(policy);
		return view(policy);
	}

	/** Kết thúc hiệu lực một lượt gán (không xóa, để giữ lịch sử); chỉ được rút ngắn, không kéo dài. */
	@Transactional
	PolicyView end(UUID tenantId, UUID policyId, UUID assignmentId, EndAssignmentRequest request) {
		access.requireCompany(PolicyPermissions.POLICY_CONFIGURE, tenantId);
		Policy policy = policy(tenantId, policyId);
		PolicyAssignment assignment = assignments.findByIdAndPolicyIdAndTenantId(assignmentId, policyId, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy lượt gán chính sách: " + assignmentId));
		if (!request.effectiveTo().isAfter(assignment.getEffectiveFrom())) throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
		if (assignment.getEffectiveTo() != null && request.effectiveTo().isAfter(assignment.getEffectiveTo()))
			throw new BusinessConflictException("Chỉ được rút ngắn hiệu lực, không kéo dài");
		assignment.endAt(request.effectiveTo());
		assignments.saveAndFlush(assignment);
		audit.record(tenantId, AuditEntityTypes.POLICY_ASSIGNMENT, assignmentId, AuditActions.UPDATED, Set.of("effectiveTo"));
		publish(policy);
		return view(policy);
	}

	private UUID target(UUID tenantId, AssignmentRequest request) {
		if (request.targetType().equals(PolicyTargetTypes.TENANT)) return tenantId; // cấp công ty: đối tượng chính là công ty
		if (request.targetId() == null) throw new IllegalArgumentException("Thiếu targetId");
		UUID owner = switch (request.targetType()) {
			case PolicyTargetTypes.ORG_UNIT -> organization.tenantOfUnit(request.targetId());
			case PolicyTargetTypes.POSITION -> employees.tenantOfPosition(request.targetId());
			default -> employees.summary(request.targetId()).tenantId();
		};
		if (!owner.equals(tenantId)) throw new AccessDeniedException("Đối tượng thuộc công ty khác");
		return request.targetId();
	}

	private void publish(Policy policy) {
		events.publishEvent(new PolicyChanged(policy.getTenantId(), policy.getId(), policy.getType(), policy.getName(), policy.getValue(),
				assignments.findByPolicyIdOrderByEffectiveFrom(policy.getId()).stream().map(a -> new PolicyChanged.Assignment(a.getId(), a.getTargetType(),
						a.getTargetId(), a.getEffectiveFrom(), a.getEffectiveTo())).toList(), Instant.now()));
	}
	private Policy policy(UUID tenantId, UUID id) {
		return policies.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy chính sách: " + id));
	}
	private PolicyView view(Policy p) {
		return new PolicyView(p.getId(), p.getTenantId(), p.getType(), p.getName(), p.getValue(), assignments.findByPolicyIdOrderByEffectiveFrom(p.getId()).stream()
				.map(a -> new AssignmentView(a.getId(), a.getTargetType(), a.getTargetId(), a.getEffectiveFrom(), a.getEffectiveTo())).toList());
	}
}
