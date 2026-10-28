package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.workflow.ApprovalFinished;
import vn.crewlink.workflow.ApprovalGateway;

@Service
class ExplanationService {
	private final AttendanceExplanationRepository explanations;
	private final AttendanceMonthClosureRepository closures;
	private final AttendanceMapper mapper;
	private final AttendanceAccess access;
	private final EmployeeQuery employees;
	private final ApprovalGateway approvals;
	private final AuditTrail audit;
	private final AttendanceMonthGuard guard;
	private final DailyAttendanceService daily;
	private final NotificationService notifications;
	ExplanationService(AttendanceExplanationRepository explanations, AttendanceMonthClosureRepository closures,
			AttendanceMapper mapper, AttendanceAccess access, EmployeeQuery employees,
			ApprovalGateway approvals, AuditTrail audit, AttendanceMonthGuard guard, DailyAttendanceService daily,
			NotificationService notifications) {
		this.explanations = explanations; this.closures = closures; this.mapper = mapper;
		this.access = access; this.employees = employees; this.approvals = approvals; this.audit = audit;
		this.guard = guard; this.daily = daily; this.notifications = notifications;
	}
	@Transactional
	ExplanationView submit(UUID tenantId, ExplanationRequest request) {
		UUID employeeId;
		if (request.employeeId() == null) employeeId = access.employeeId(AttendancePermissions.ATTENDANCE_PUNCH);
		else {
			access.requireCompany(AttendancePermissions.ATTENDANCE_EXPLAIN_ON_BEHALF, tenantId);
			employeeId = request.employeeId();
		}
		if (!employees.summary(employeeId).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		if (request.workDate().isAfter(LocalDate.now()) || request.workDate().isBefore(LocalDate.now().minusDays(60)))
			throw new IllegalArgumentException("Giải trình chỉ áp dụng trong 60 ngày gần đây");
		guard.lock(tenantId, request.workDate());
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, request.workDate().getYear(), request.workDate().getMonthValue()))
			throw new BusinessConflictException("Tháng công đã chốt");
		AttendanceExplanation saved = explanations.save(new AttendanceExplanation(tenantId, employeeId,
				request.workDate(), request.reason()));
		saved.submitted(request.employeeId() == null ? approvals.submit(tenantId, "ATTENDANCE_EXPLANATION", saved.getId())
				: approvals.submitFor(tenantId, "ATTENDANCE_EXPLANATION", saved.getId(), employeeId));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_EXPLANATION, saved.getId(), AuditActions.SUBMITTED,
				Set.of("workDate", "reason", "approvalRequestId"));
		return mapper.toView(saved);
	}
	@Transactional(readOnly = true)
	List<ExplanationView> list(UUID tenantId, LocalDate from, LocalDate to) {
		var visible = access.visible(AttendancePermissions.ATTENDANCE_READ, tenantId, from, to);
		return explanations.findByTenantIdAndWorkDateBetween(tenantId, from, to).stream()
				.filter(e -> visible.contains(e.getEmployeeId())).map(mapper::toView).toList();
	}
	@ApplicationModuleListener
	void approvalFinished(ApprovalFinished event) {
		if (!event.documentType().equals("ATTENDANCE_EXPLANATION")) return;
		AttendanceExplanation explanation = explanations.findByIdAndTenantId(event.documentId(), event.tenantId())
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy giải trình"));
		if (!event.requestId().equals(explanation.getApprovalRequestId()) || !explanation.getStatus().equals("PENDING"))
			throw new BusinessConflictException("Kết quả duyệt giải trình không khớp");
		explanation.finished(event.outcome());
		audit.record(event.tenantId(), AuditEntityTypes.ATTENDANCE_EXPLANATION, explanation.getId(), event.outcome(), Set.of("status"));
		daily.recalculate(event.tenantId(), explanation.getEmployeeId(), explanation.getWorkDate(), explanation.getWorkDate(), false);
		if (event.requesterUserId() != null) {
			notifications.notify(new NotificationCommand(
					event.tenantId(),
					event.requesterUserId(),
					"EXPLANATION_DECISION",
					Map.of("outcome", event.outcome(), "workDate", explanation.getWorkDate().toString()),
					Map.of("path", "/attendance"),
					null,
					"explanation:decision:" + explanation.getId() + ":" + event.outcome(),
					null));
		}
	}
}
