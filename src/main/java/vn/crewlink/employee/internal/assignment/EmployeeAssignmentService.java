package vn.crewlink.employee.internal.assignment;

import vn.crewlink.employee.internal.access.EmployeeAccess;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.employee.internal.profile.EmployeeRepository;

/**
 * Điều động nhân viên (đổi phòng ban / vị trí / công trình / quản lý trực
 * tiếp) theo effective dating: đóng khoảng hiệu lực cũ, mở khoảng mới.
 * <p>
 * Sprint 0 chưa có Workflow Core nên điều động có hiệu lực ngay khi gọi
 * (bỏ qua bước phê duyệt được mô tả trong ERD §5.2).
 */
@Service
class EmployeeAssignmentService {

	private final EmployeeRepository employeeRepository;
	private final EmployeeAssignmentRepository assignmentRepository;
	private final ApplicationEventPublisher events;
	private final EmployeeAccess access;

	EmployeeAssignmentService(EmployeeRepository employeeRepository,
			EmployeeAssignmentRepository assignmentRepository, ApplicationEventPublisher events,
			EmployeeAccess access) {
		this.employeeRepository = employeeRepository;
		this.assignmentRepository = assignmentRepository;
		this.events = events;
		this.access = access;
	}

	@Transactional
	EmployeeAssignment reassign(UUID employeeId, ReassignEmployeeRequest request) {
		access.requireEmployee("EMPLOYEE_ASSIGNMENT_WRITE", employeeId);
		var employee = employeeRepository.findById(employeeId)
				.orElseThrow(() -> new NoSuchElementException("Employee not found: " + employeeId));
		access.requireDestination("EMPLOYEE_ASSIGNMENT_WRITE", employee.getTenantId(),
				request.orgUnitId(), request.workSiteId(), request.effectiveFrom());

		access.requirePosition(request.positionId(), request.orgUnitId());

		// Hibernate flush theo thứ tự insert trước update; nếu không flush ngay,
		// bản ghi mới (insert) có thể được gửi tới DB trước khi bản ghi cũ được
		// đóng (update), khiến exclusion constraint từ chối do "chồng lấn" tạm
		// thời — dù logic effective dating là đúng.
		assignmentRepository.findByEmployeeIdAndEffectiveToIsNull(employeeId).ifPresent(current -> {
			current.closeAt(request.effectiveFrom());
			assignmentRepository.saveAndFlush(current);
		});

		EmployeeAssignment created = assignmentRepository.save(new EmployeeAssignment(
				employeeId,
				request.orgUnitId(),
				request.positionId(),
				request.workSiteId(),
				request.managerId(),
				request.assignmentType(),
				request.effectiveFrom(),
				request.reason()));

		events.publishEvent(new EmployeeAssignmentChanged(
				created.getId(),
				employee.getTenantId(),
				employeeId,
				created.getOrgUnitId(),
				created.getPositionId(),
				created.getWorkSiteId(),
				created.getManagerId(),
				created.getAssignmentType(),
				created.getEffectiveFrom(),
				created.getEffectiveTo(),
				Instant.now()));

		return created;
	}

	@Transactional(readOnly = true)
	List<EmployeeAssignmentResponse> history(UUID employeeId, LocalDate from, LocalDate to) {
		access.requireEmployee("EMPLOYEE_ASSIGNMENT_READ", employeeId);
		return assignmentRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId).stream()
				.filter(a -> from == null || a.getEffectiveTo() == null || !a.getEffectiveTo().isBefore(from))
				.filter(a -> to == null || !a.getEffectiveFrom().isAfter(to))
				.map(EmployeeAssignmentResponse::from).toList();
	}
}
