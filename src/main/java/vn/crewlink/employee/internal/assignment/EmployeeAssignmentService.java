package vn.crewlink.employee.internal.assignment;

import java.time.Instant;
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

	EmployeeAssignmentService(EmployeeRepository employeeRepository,
			EmployeeAssignmentRepository assignmentRepository, ApplicationEventPublisher events) {
		this.employeeRepository = employeeRepository;
		this.assignmentRepository = assignmentRepository;
		this.events = events;
	}

	@Transactional
	EmployeeAssignment reassign(UUID employeeId, ReassignEmployeeRequest request) {
		if (!employeeRepository.existsById(employeeId)) {
			throw new NoSuchElementException("Employee not found: " + employeeId);
		}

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
}
