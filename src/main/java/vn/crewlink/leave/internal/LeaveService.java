package vn.crewlink.leave.internal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.leave.LeavePermissions;
import vn.crewlink.leave.LeaveSettings;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.policy.PolicyTypes;
import vn.crewlink.workflow.ApprovalFinished;
import vn.crewlink.workflow.ApprovalGateway;

@Service
class LeaveService {
	private static final Set<String> KINDS = Set.of("ANNUAL", "UNPAID", "STATUTORY", "OVERTIME", "BUSINESS_TRIP", "LATE", "EARLY");
	private final LeaveRequestRepository requests;
	private final LeaveMapper mapper;
	private final LeaveAccess access;
	private final EmployeeQuery employees;
	private final SettingService settings;
	private final ApprovalGateway approvals;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final org.springframework.context.ApplicationEventPublisher events;
	private final NotificationService notifications;
	private final PolicyQuery policies;
	LeaveService(LeaveRequestRepository requests, LeaveMapper mapper, LeaveAccess access, EmployeeQuery employees,
			SettingService settings, ApprovalGateway approvals, AuditTrail audit, JdbcTemplate jdbc,
			org.springframework.context.ApplicationEventPublisher events, NotificationService notifications,
			PolicyQuery policies) {
		this.requests = requests; this.mapper = mapper; this.access = access; this.employees = employees;
		this.settings = settings; this.approvals = approvals; this.audit = audit; this.jdbc = jdbc;
		this.events = events; this.notifications = notifications; this.policies = policies;
	}
	@Transactional
	LeaveView submit(UUID tenantId, SubmitLeaveRequest input) {
		UUID employeeId = access.submitter(tenantId, input.employeeId());
		var employee = employees.summary(employeeId);
		if (!employee.status().equals("ACTIVE") || employee.hiredAt() != null && input.startDate().isBefore(employee.hiredAt()))
			throw new BusinessConflictException("Nhân viên không hoạt động tại ngày bắt đầu đơn");
		if (!KINDS.contains(input.kind()) || input.startDate().isAfter(input.endDate())
				|| input.startDate().getYear() != input.endDate().getYear()
				|| input.endDate().isAfter(LocalDate.now().plusYears(2))
				|| input.startDate().isBefore(LocalDate.now().minusYears(1))
				|| (Set.of("OVERTIME", "LATE", "EARLY").contains(input.kind()) != (input.requestedMinutes() != null))
				|| input.requestedMinutes() != null && (input.requestedMinutes() < 1 || input.requestedMinutes() > 1440))
			throw new IllegalArgumentException("Loại đơn, khoảng ngày hoặc số phút không hợp lệ");
		lock(tenantId, employeeId, input.startDate().getYear());
		var overlapping = requests.findByTenantIdAndEmployeeIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
				tenantId, employeeId, input.endDate(), input.startDate());
		if (Set.of("ANNUAL", "UNPAID", "STATUTORY").contains(input.kind()) && overlapping.stream().anyMatch(r ->
				Set.of("ANNUAL", "UNPAID", "STATUTORY").contains(r.getKind()) && !r.getStatus().equals("REJECTED")))
			throw new BusinessConflictException("Đã có đơn nghỉ trùng ngày");
		if (input.kind().equals("ANNUAL")) {
			int days = workdays(input.startDate(), input.endDate());
			if (days < 1 || computeBalance(tenantId, employeeId, input.startDate().getYear()).remainingDays() < days)
				throw new BusinessConflictException("Quỹ phép còn lại không đủ");
		}
		LeaveRequest saved = requests.save(new LeaveRequest(tenantId, employeeId, input.kind(), input.startDate(),
				input.endDate(), input.requestedMinutes(), input.reason()));
		saved.submitted(input.employeeId() == null ? approvals.submit(tenantId, "LEAVE_REQUEST", saved.getId())
				: approvals.submitFor(tenantId, "LEAVE_REQUEST", saved.getId(), employeeId));
		audit.record(tenantId, AuditEntityTypes.LEAVE_REQUEST, saved.getId(), AuditActions.SUBMITTED, Set.of("kind", "startDate", "endDate", "requestedMinutes"));
		return mapper.toView(saved);
	}
	@Transactional(readOnly = true)
	LeaveBalanceView balance(UUID tenantId, UUID employeeId, int year) {
		access.requireRead(LeavePermissions.LEAVE_READ, tenantId, employeeId, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
		return computeBalance(tenantId, employeeId, year);
	}
	private LeaveBalanceView computeBalance(UUID tenantId, UUID employeeId, int year) {
		if (year < 2000 || year > 2100) throw new IllegalArgumentException("Năm không hợp lệ");
		var employee = employees.summary(employeeId);
		if (!employee.tenantId().equals(tenantId)) throw new NoSuchElementException("Không tìm thấy nhân viên trong tenant");
		var policy = leavePolicy(tenantId, employeeId, year);
		int annualBase = policyOrSetting(policy, LeaveSettings.POLICY_ANNUAL_DAYS, tenantId, LeaveSettings.ANNUAL_DAYS);
		int annual = annualBase;
		if (employee.hiredAt() != null && employee.hiredAt().isAfter(LocalDate.of(year, 12, 31))) annual = 0;
		int step = policyOrSetting(policy, LeaveSettings.POLICY_SENIORITY_YEARS, tenantId, LeaveSettings.SENIORITY_YEARS);
		int seniority = step == 0 || employee.hiredAt() == null ? 0 :
				(int) Math.max(0, ChronoUnit.YEARS.between(employee.hiredAt(), LocalDate.of(year, 1, 1))) / step;
		int carryMax = policyOrSetting(policy, LeaveSettings.POLICY_CARRYOVER_MAX_DAYS, tenantId, LeaveSettings.CARRYOVER_MAX_DAYS);
		int expiryMonth = policyOrSetting(policy, LeaveSettings.POLICY_CARRYOVER_EXPIRY_MONTH, tenantId, LeaveSettings.CARRYOVER_EXPIRY_MONTH);
		if (expiryMonth > 12) throw new IllegalArgumentException("Tháng hết hạn phép chuyển không hợp lệ");
		int carried = 0;
		if (carryMax > 0 && year == LocalDate.now().getYear()
				&& (expiryMonth == 0 || LocalDate.now().getMonthValue() <= expiryMonth)) {
			int priorSeniority = step == 0 || employee.hiredAt() == null ? 0 :
					(int) Math.max(0, ChronoUnit.YEARS.between(employee.hiredAt(), LocalDate.of(year - 1, 1, 1))) / step;
			int priorUsed = days(requests.findByTenantIdAndEmployeeIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
					tenantId, employeeId, LocalDate.of(year - 1, 12, 31), LocalDate.of(year - 1, 1, 1)), "APPROVED");
			int priorAnnual = employee.hiredAt() != null && employee.hiredAt().isAfter(LocalDate.of(year - 1, 12, 31)) ? 0
					: annualBase;
			carried = Math.min(carryMax, Math.max(0, priorAnnual + priorSeniority - priorUsed));
		}
		List<LeaveRequest> current = requests.findByTenantIdAndEmployeeIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
				tenantId, employeeId, LocalDate.of(year, 12, 31), LocalDate.of(year, 1, 1));
		int used = days(current, "APPROVED"), pending = days(current, "PENDING");
		return new LeaveBalanceView(year, annual, seniority, carried, used, pending,
				annual + seniority + carried - used - pending);
	}
	/**
	 * Chính sách LEAVE cụ thể nhất của nhân viên (nguồn Postgres) tại ngày tham chiếu của năm đang xem: năm hiện tại dùng hôm nay,
	 * năm quá khứ dùng cuối năm, năm tương lai dùng đầu năm. Nhân viên chưa có điều động hiệu lực thì không có chính sách theo cấp.
	 */
	private Map<String, Object> leavePolicy(UUID tenantId, UUID employeeId, int year) {
		LocalDate today = LocalDate.now();
		LocalDate reference = year == today.getYear() ? today : year < today.getYear() ? LocalDate.of(year, 12, 31) : LocalDate.of(year, 1, 1);
		// Kiểm trước thay vì bắt lỗi: lỗi chạy qua proxy @Transactional của PolicyQuery sẽ đánh dấu transaction ngoài chỉ-rollback.
		if (employees.findAssignmentAt(employeeId, reference).isEmpty()) return Map.of();
		return policies.resolve(tenantId, employeeId, PolicyTypes.LEAVE, reference).map(PolicyResolution::value).orElse(Map.of());
	}
	/** Khóa có trong chính sách thì thắng tham số tenant (chính sách là cụ thể hơn); vẫn kiểm tra hợp lệ vì JSON chính sách là tự do. */
	private int policyOrSetting(Map<String, Object> policy, String key, UUID tenantId, vn.crewlink.platform.SettingKey<Integer> setting) {
		Object raw = policy.get(key);
		if (raw == null) return nonnegative(settings.getTenantSetting(tenantId, setting));
		if (!(raw instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) throw new IllegalArgumentException("Chính sách phép có khóa " + key + " không hợp lệ");
		return nonnegative(n.intValue());
	}
	private int days(List<LeaveRequest> items, String status) {
		return items.stream().filter(r -> r.getKind().equals("ANNUAL") && r.getStatus().equals(status))
				.mapToInt(r -> workdays(r.getStartDate(), r.getEndDate())).sum();
	}
	private int workdays(LocalDate from, LocalDate to) {
		int count = 0;
		for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1))
			if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY) count++;
		return count;
	}
	private int nonnegative(Integer value) {
		if (value == null || value < 0 || value > 365) throw new IllegalArgumentException("Chính sách phép tenant không hợp lệ");
		return value;
	}
	@Transactional(readOnly = true)
	List<LeaveView> list(UUID tenantId, UUID employeeId, int year) {
		access.requireRead(LeavePermissions.LEAVE_READ, tenantId, employeeId, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
		return requests.findByTenantIdAndEmployeeIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId,
				employeeId, LocalDate.of(year, 12, 31), LocalDate.of(year, 1, 1)).stream().map(mapper::toView).toList();
	}
	@ApplicationModuleListener
	void approvalFinished(ApprovalFinished event) {
		if (!event.documentType().equals("LEAVE_REQUEST")) return;
		var match = requests.findByIdAndTenantId(event.documentId(), event.tenantId());
		if (match.isEmpty()) return;
		LeaveRequest request = match.get();
		if (!event.requestId().equals(request.getApprovalRequestId()) || !request.getStatus().equals("PENDING")
				|| !Set.of("APPROVED", "REJECTED").contains(event.outcome()))
			throw new BusinessConflictException("Kết quả duyệt đơn không hợp lệ");
		lock(event.tenantId(), request.getEmployeeId(), request.getStartDate().getYear());
		request.finish(event.outcome());
		audit.record(event.tenantId(), AuditEntityTypes.LEAVE_REQUEST, request.getId(), event.outcome(), Set.of("status"));
		// Công ngày của các ngày trong đơn phải tính lại theo kết quả duyệt.
		events.publishEvent(new vn.crewlink.leave.LeaveDecided(event.tenantId(), request.getEmployeeId(), request.getKind(),
				request.getStartDate(), request.getEndDate(), event.outcome(), java.time.Instant.now()));
		if (event.requesterUserId() != null) {
			notifications.notify(new NotificationCommand(
					event.tenantId(),
					event.requesterUserId(),
					"LEAVE_DECISION",
					Map.of(
							"outcome", event.outcome(),
							"kind", request.getKind(),
							"startDate", request.getStartDate().toString(),
							"endDate", request.getEndDate().toString()),
					Map.of("path", "/leave"),
					null,
					"leave:decision:" + request.getId() + ":" + event.outcome(),
					null));
		}
	}
	private void lock(UUID tenantId, UUID employeeId, int year) {
		jdbc.execute("SELECT pg_advisory_xact_lock(" + ((long) tenantId.hashCode() << 32 | (employeeId.hashCode() ^ year) & 0xffffffffL) + ")");
	}
}
