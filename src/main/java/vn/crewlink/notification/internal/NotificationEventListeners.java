package vn.crewlink.notification.internal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.AttendancePunchAdjusted;
import vn.crewlink.attendance.TimesheetDisputeChanged;
import vn.crewlink.attendance.TimesheetReviewChanged;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.payroll.PayrollRunLocked;
import vn.crewlink.platform.SettingService;

/**
 * Biến sự kiện nghiệp vụ thành thông báo. Nội dung chỉ nêu việc cần làm, không chứa số tiền lương hay lý do đơn,
 * vì email/ZNS đi ra ngoài hệ thống. Người nhận được suy ra từ cây tổ chức tại cuối kỳ, giống luồng xác nhận công.
 */
@Component
class NotificationEventListeners {
	private static final DateTimeFormatter DEADLINE = DateTimeFormatter.ofPattern("dd/MM HH:mm");
	private static final Map<String, String> LEAVE_LABEL = Map.of("ANNUAL", "nghỉ phép năm", "UNPAID", "nghỉ không lương",
			"STATUTORY", "nghỉ chế độ", "OVERTIME", "làm thêm giờ", "BUSINESS_TRIP", "công tác", "LATE", "đi muộn", "EARLY", "về sớm");
	private final NotificationService notifications;
	private final OrganizationQuery organizations;
	private final EmployeeQuery employees;
	private final UserDirectory users;
	private final SettingService settings;
	NotificationEventListeners(NotificationService notifications, OrganizationQuery organizations, EmployeeQuery employees,
			UserDirectory users, SettingService settings) {
		this.notifications = notifications; this.organizations = organizations; this.employees = employees;
		this.users = users; this.settings = settings;
	}

	@ApplicationModuleListener
	void reviewChanged(TimesheetReviewChanged e) {
		YearMonth ym = YearMonth.of(e.year(), e.month());
		LocalDate end = ym.atEndOfMonth();
		String unit = organizations.unitNameAt(e.orgUnitId(), end), period = e.month() + "/" + e.year();
		String key = "review:" + e.orgUnitId() + ":" + ym + ":" + e.action() + ":" + e.occurredAt().toEpochMilli();
		switch (e.action()) {
			case "TEAM_CONFIRMED" -> {
				notifications.send(e.tenantId(), usersOf(nearestAncestorHead(e.orgUnitId(), end)), "TIMESHEET_MANAGER_TODO",
						"Bảng công chờ bạn xác nhận", "Tổ trưởng đã xác nhận bảng công " + unit + " tháng " + period + "; đến lượt quản lý xác nhận.", "/attendance", key + ":m");
				String deadline = e.disputeUntil() == null ? "" : " Bạn có thể khiếu nại đến " + DEADLINE.format(e.disputeUntil().atZone(zone(e.tenantId()))) + ".";
				notifications.send(e.tenantId(), usersOf(members(e.tenantId(), e.orgUnitId(), ym)), "TIMESHEET_REVIEW_OPEN",
						"Bảng công tháng " + period + " đã sẵn sàng", "Bảng công " + unit + " tháng " + period + " đã được tổ trưởng xác nhận." + deadline, "/attendance", key + ":e");
			}
			case "MANAGER_CONFIRMED" -> notifications.send(e.tenantId(), users.usersWithPermission(e.tenantId(), AttendancePermissions.ATTENDANCE_CLOSE),
					"TIMESHEET_READY_TO_CLOSE", "Bảng công đã đủ hai cấp xác nhận", unit + " tháng " + period + " sẵn sàng để HR chốt công.", "/attendance", key);
			case "RETURNED" -> notifications.send(e.tenantId(), usersOf(organizations.headAt(e.orgUnitId(), end).stream().toList()), "TIMESHEET_RETURNED",
					"Bảng công bị trả về", "Bảng công " + unit + " tháng " + period + " bị trả về; vui lòng rà soát và xác nhận lại.", "/attendance", key);
			default -> { }
		}
	}

	@ApplicationModuleListener
	void disputeChanged(TimesheetDisputeChanged e) {
		LocalDate end = YearMonth.from(e.workDate()).atEndOfMonth();
		String key = "dispute:" + e.disputeId() + ":" + e.action();
		String date = e.workDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
		if (e.action().equals("SUBMITTED")) {
			String name = employees.summary(e.employeeId()).fullName();
			notifications.send(e.tenantId(), usersOf(organizations.headAt(e.orgUnitId(), end).stream().toList()), "TIMESHEET_DISPUTE_TODO",
					"Có khiếu nại công cần xử lý", name + " khiếu nại công ngày " + date + ".", "/attendance", key);
		} else {
			boolean accepted = e.action().equals("ACCEPTED");
			notifications.send(e.tenantId(), usersOf(List.of(e.employeeId())), "TIMESHEET_DISPUTE_RESOLVED",
					accepted ? "Khiếu nại công được chấp nhận" : "Khiếu nại công bị từ chối",
					"Khiếu nại công ngày " + date + (accepted ? " đã được chấp nhận; công sẽ được điều chỉnh." : " đã được xem xét và từ chối. Xem phản hồi trong ứng dụng."), "/attendance", key);
		}
	}

	/** Minh bạch với nhân viên khi HR chỉnh log của mình; không nêu lý do hay giờ cụ thể vì thông báo có thể ra ngoài hệ thống. */
	@ApplicationModuleListener
	void punchAdjusted(AttendancePunchAdjusted e) {
		String date = e.workDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
		notifications.send(e.tenantId(), usersOf(List.of(e.employeeId())), "TIMESHEET_ADJUSTED", "HR đã điều chỉnh chấm công của bạn",
				"Chấm công ngày " + date + " vừa được HR " + (e.action().equals("ADDED") ? "bổ sung" : e.action().equals("VOIDED") ? "hủy một lượt" : "sửa")
						+ ". Mở bảng công để xem; nếu có sai sót bạn có thể khiếu nại.", "/attendance",
				"adjust:" + e.employeeId() + ":" + e.workDate() + ":" + e.action() + ":" + e.occurredAt().toEpochMilli());
	}

	@ApplicationModuleListener
	void leaveDecided(LeaveDecided e) {
		String label = LEAVE_LABEL.getOrDefault(e.kind(), "đơn từ");
		boolean approved = e.outcome().equals("APPROVED");
		DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM");
		String range = e.startDate().equals(e.endDate()) ? e.startDate().format(f) : e.startDate().format(f) + "–" + e.endDate().format(f);
		notifications.send(e.tenantId(), usersOf(List.of(e.employeeId())), "LEAVE_DECIDED", approved ? "Đơn được duyệt" : "Đơn bị từ chối",
				"Đơn " + label + " " + range + (approved ? " đã được duyệt." : " đã bị từ chối."), "/leave",
				"leave:" + e.employeeId() + ":" + e.kind() + ":" + e.startDate() + ":" + e.endDate() + ":" + e.outcome());
	}

	@ApplicationModuleListener
	void payrollLocked(PayrollRunLocked e) {
		notifications.send(e.tenantId(), usersOf(e.employeeIds()), "PAYSLIP_READY", "Phiếu lương đã sẵn sàng",
				"Phiếu lương tháng " + e.month() + "/" + e.year() + " đã được duyệt. Xem trong mục Phiếu lương của tôi.", "/payslips", "payroll:" + e.runId());
	}

	private List<UUID> usersOf(java.util.Collection<UUID> employeeIds) {
		return new ArrayList<>(users.usersOfEmployees(new HashSet<>(employeeIds)).values());
	}
	private Set<UUID> members(UUID tenantId, UUID unitId, YearMonth ym) {
		Set<UUID> result = new HashSet<>();
		for (EmployeeQuery.Placement p : employees.placements(tenantId, ym.atDay(1), ym.atEndOfMonth()))
			if (p.orgUnitId().equals(unitId)) result.add(p.employeeId());
		return result;
	}
	/** Quản lý cấp 2 = trưởng đơn vị cấp trên gần nhất có chỉ định trưởng. */
	private List<UUID> nearestAncestorHead(UUID unitId, LocalDate date) {
		UUID current = unitId;
		for (int depth = 0; depth < 20; depth++) {
			var parent = organizations.parentAt(current, date);
			if (parent.isEmpty()) return List.of();
			current = parent.get();
			var head = organizations.headAt(current, date);
			if (head.isPresent()) return List.of(head.get());
		}
		return List.of();
	}
	private ZoneId zone(UUID tenantId) { return ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE)); }
}
