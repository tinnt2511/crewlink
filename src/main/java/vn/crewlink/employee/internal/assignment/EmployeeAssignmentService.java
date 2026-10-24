package vn.crewlink.employee.internal.assignment;

import vn.crewlink.employee.internal.access.EmployeeAccess;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.employee.EmployeePermissions;
import vn.crewlink.employee.internal.profile.EmployeeRepository;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.platform.BusinessConflictException;

/**
 * Điều động nhân viên (đổi phòng ban / vị trí / công trình / quản lý trực
 * tiếp) theo effective dating: đóng khoảng hiệu lực cũ, mở khoảng mới.
 * <p>
 * Điều động được ghi nhận ngay khi gọi, với ngày hiệu lực do người dùng chọn
 * để hỗ trợ nhập hồ sơ sau ngày điều động.
 */
@Service
class EmployeeAssignmentService {

	private final EmployeeRepository employeeRepository;
	private final EmployeeAssignmentRepository assignmentRepository;
	private final ApplicationEventPublisher events;
	private final EmployeeAccess access;
	private final AuditTrail audit;

	EmployeeAssignmentService(EmployeeRepository employeeRepository,
			EmployeeAssignmentRepository assignmentRepository, ApplicationEventPublisher events,
			EmployeeAccess access, AuditTrail audit) {
		this.employeeRepository = employeeRepository;
		this.assignmentRepository = assignmentRepository;
		this.events = events;
		this.access = access;
		this.audit = audit;
	}

	@Transactional
	EmployeeAssignment reassign(UUID employeeId, ReassignEmployeeRequest request) {
		access.requireEmployee(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employeeId);
		var employee = employeeRepository.findById(employeeId)
				.orElseThrow(() -> new NoSuchElementException("Employee not found: " + employeeId));
		access.requireDestination(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employee.getTenantId(),
				request.orgUnitId(), request.workSiteId(), request.effectiveFrom());

		access.requirePosition(request.positionId(), request.orgUnitId());

		LocalDate effectiveFrom = request.effectiveFrom();
		List<EmployeeAssignment> timeline = assignmentRepository
				.findByEmployeeIdAndStatusOrderByEffectiveFromDesc(employeeId, EmployeeAssignment.ACTIVE);
		EmployeeAssignment containing = timeline.stream()
				.filter(assignment -> !effectiveFrom.isBefore(assignment.getEffectiveFrom())
						&& (assignment.getEffectiveTo() == null || effectiveFrom.isBefore(assignment.getEffectiveTo())))
				.findFirst()
				.orElse(null);

		if (containing != null && effectiveFrom.equals(containing.getEffectiveFrom())) {
			Set<String> changedFields = changedFields(containing, new UpdateEmployeeAssignmentRequest(
					request.orgUnitId(), request.positionId(), request.workSiteId(), request.managerId(),
					request.assignmentType(), request.reason()));
			if (!changedFields.isEmpty()) {
				containing.updateDetails(request.orgUnitId(), request.positionId(), request.workSiteId(),
						request.managerId(), request.assignmentType(), request.reason());
				assignmentRepository.saveAndFlush(containing);
				audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE_ASSIGNMENT, containing.getId(),
						AuditActions.UPDATED, changedFields);
				publishChanged(employee.getTenantId(), containing);
			}
			return containing;
		}

		LocalDate effectiveTo = containing == null
				? timeline.stream()
						.map(EmployeeAssignment::getEffectiveFrom)
						.filter(start -> start.isAfter(effectiveFrom))
						.min(Comparator.naturalOrder())
						.orElse(null)
				: containing.getEffectiveTo();

		if (containing != null) {
			containing.closeAt(effectiveFrom);
			assignmentRepository.saveAndFlush(containing);
			publishChanged(employee.getTenantId(), containing);
		}

		EmployeeAssignment created = assignmentRepository.saveAndFlush(new EmployeeAssignment(
				employeeId,
				request.orgUnitId(),
				request.positionId(),
				request.workSiteId(),
				request.managerId(),
				request.assignmentType(),
				effectiveFrom,
				effectiveTo,
				request.reason()));

		publishChanged(employee.getTenantId(), created);
		return created;
	}

	@Transactional
	EmployeeAssignment correct(UUID employeeId, UUID assignmentId, UpdateEmployeeAssignmentRequest request) {
		access.requireEmployee(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employeeId);
		var employee = employeeRepository.findById(employeeId)
				.orElseThrow(() -> new NoSuchElementException("Employee not found: " + employeeId));
		EmployeeAssignment assignment = assignmentRepository.findByIdAndEmployeeId(assignmentId, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Assignment not found: " + assignmentId));
		if (assignment.isCanceled()) throw new BusinessConflictException("Không thể sửa lệnh điều động đã hủy");

		access.requireDestination(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employee.getTenantId(),
				request.orgUnitId(), request.workSiteId(), assignment.getEffectiveFrom());
		access.requirePosition(request.positionId(), request.orgUnitId());

		Set<String> changedFields = changedFields(assignment, request);
		if (changedFields.isEmpty()) return assignment;

		assignment.updateDetails(request.orgUnitId(), request.positionId(), request.workSiteId(),
				request.managerId(), request.assignmentType(), request.reason());
		assignmentRepository.saveAndFlush(assignment);
		audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE_ASSIGNMENT, assignmentId,
				AuditActions.UPDATED, changedFields);
		publishChanged(employee.getTenantId(), assignment);
		return assignment;
	}

	@Transactional
	EmployeeAssignment cancel(UUID employeeId, UUID assignmentId, CancelEmployeeAssignmentRequest request) {
		access.requireEmployee(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employeeId);
		var employee = employeeRepository.findById(employeeId)
				.orElseThrow(() -> new NoSuchElementException("Employee not found: " + employeeId));
		EmployeeAssignment assignment = assignmentRepository.findByIdAndEmployeeId(assignmentId, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Assignment not found: " + assignmentId));
		if (assignment.isCanceled()) throw new BusinessConflictException("Lệnh điều động đã được hủy");
		access.requireDestination(EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE, employee.getTenantId(),
				assignment.getOrgUnitId(), assignment.getWorkSiteId(), assignment.getEffectiveFrom());

		// Hủy trước rồi mới mở rộng dòng liền trước, vì exclusion constraint chỉ áp dụng
		// cho lệnh đang hoạt động và được kiểm tra ngay tại mỗi flush.
		assignment.cancel(request.reason().strip(), access.userId(), Instant.now());
		assignmentRepository.saveAndFlush(assignment);
		audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE_ASSIGNMENT, assignmentId,
				AuditActions.CANCELED, Set.of("status", "canceledAt", "canceledBy", "cancellationReason"));
		publishChanged(employee.getTenantId(), assignment);

		assignmentRepository.findByEmployeeIdAndStatusOrderByEffectiveFromDesc(employeeId, EmployeeAssignment.ACTIVE).stream()
				.filter(previous -> assignment.getEffectiveFrom().equals(previous.getEffectiveTo()))
				.findFirst()
				.ifPresent(previous -> {
					previous.closeAt(assignment.getEffectiveTo());
					assignmentRepository.saveAndFlush(previous);
					audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE_ASSIGNMENT, previous.getId(),
							AuditActions.UPDATED, Set.of("effectiveTo"));
					publishChanged(employee.getTenantId(), previous);
				});
		return assignment;
	}

	private Set<String> changedFields(EmployeeAssignment assignment, UpdateEmployeeAssignmentRequest request) {
		Set<String> changed = new java.util.HashSet<>();
		if (!Objects.equals(assignment.getOrgUnitId(), request.orgUnitId())) changed.add("orgUnitId");
		if (!Objects.equals(assignment.getPositionId(), request.positionId())) changed.add("positionId");
		if (!Objects.equals(assignment.getWorkSiteId(), request.workSiteId())) changed.add("workSiteId");
		if (!Objects.equals(assignment.getManagerId(), request.managerId())) changed.add("managerId");
		if (!Objects.equals(assignment.getAssignmentType(), request.assignmentType())) changed.add("assignmentType");
		if (!Objects.equals(assignment.getReason(), request.reason())) changed.add("reason");
		return Set.copyOf(changed);
	}

	private void publishChanged(UUID tenantId, EmployeeAssignment assignment) {
		events.publishEvent(new EmployeeAssignmentChanged(
				assignment.getId(),
				tenantId,
				assignment.getEmployeeId(),
				assignment.getOrgUnitId(),
				assignment.getPositionId(),
				assignment.getWorkSiteId(),
				assignment.getManagerId(),
				assignment.getAssignmentType(),
				assignment.getEffectiveFrom(),
				assignment.getEffectiveTo(),
				assignment.isCanceled(),
				Instant.now()));
	}

	@Transactional(readOnly = true)
	List<EmployeeAssignmentResponse> history(UUID employeeId, LocalDate from, LocalDate to) {
		access.requireEmployee(EmployeePermissions.EMPLOYEE_ASSIGNMENT_READ, employeeId);
		return assignmentRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId).stream()
				.filter(a -> from == null || a.getEffectiveTo() == null || !a.getEffectiveTo().isBefore(from))
				.filter(a -> to == null || !a.getEffectiveFrom().isAfter(to))
				.map(EmployeeAssignmentResponse::from).toList();
	}
}
