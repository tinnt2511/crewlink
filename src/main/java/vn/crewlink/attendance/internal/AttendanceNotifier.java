package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.AttendancePunchAdjusted;
import vn.crewlink.attendance.TimesheetDisputeChanged;
import vn.crewlink.attendance.TimesheetReviewChanged;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;

/**
 * Producer thông báo của module công (ES-04), gọi {@link NotificationService} của platform theo mẫu `TIMESHEET_*`.
 * Chạy sau commit trong listener riêng nên lỗi gửi không làm hỏng nghiệp vụ; mỗi người nhận được thử độc lập.
 * Người nhận suy ra từ cây tổ chức tại cuối kỳ, giống luồng xác nhận công. Tham số chỉ là mã/tên/ngày, không có lý do hay số tiền.
 */
@Component
class AttendanceNotifier {
	private static final Logger log = LoggerFactory.getLogger(AttendanceNotifier.class);
	private static final DateTimeFormatter DEADLINE = DateTimeFormatter.ofPattern("dd/MM HH:mm");
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private final NotificationService notifications;
	private final OrganizationQuery organizations;
	private final EmployeeQuery employees;
	private final UserDirectory users;
	private final SettingService settings;
	AttendanceNotifier(NotificationService notifications, OrganizationQuery organizations, EmployeeQuery employees,
			UserDirectory users, SettingService settings) {
		this.notifications = notifications; this.organizations = organizations; this.employees = employees;
		this.users = users; this.settings = settings;
	}

	@ApplicationModuleListener
	void reviewChanged(TimesheetReviewChanged e) {
		YearMonth ym = YearMonth.of(e.year(), e.month());
		LocalDate end = ym.atEndOfMonth();
		String unit = organizations.unitNameAt(e.orgUnitId(), end), period = e.month() + "/" + e.year();
		String key = "ts-review:" + e.orgUnitId() + ":" + ym + ":" + e.action() + ":" + e.occurredAt().toEpochMilli();
		switch (e.action()) {
			case "TEAM_CONFIRMED" -> {
				send(e.tenantId(), usersOf(nearestAncestorHead(e.orgUnitId(), end)), "TIMESHEET_MANAGER_TODO",
						Map.of("unit", unit, "period", period), "/attendance", key + ":m");
				String note = e.disputeUntil() == null ? "" : " Bạn có thể khiếu nại đến " + DEADLINE.format(e.disputeUntil().atZone(zone(e.tenantId()))) + ".";
				send(e.tenantId(), usersOf(members(e.tenantId(), e.orgUnitId(), ym)), "TIMESHEET_REVIEW_OPEN",
						Map.of("unit", unit, "period", period, "deadlineNote", note), "/attendance", key + ":e");
			}
			case "MANAGER_CONFIRMED" -> send(e.tenantId(), users.usersWithPermission(e.tenantId(), AttendancePermissions.ATTENDANCE_CLOSE),
					"TIMESHEET_READY_TO_CLOSE", Map.of("unit", unit, "period", period), "/attendance", key);
			case "RETURNED" -> send(e.tenantId(), usersOf(organizations.headAt(e.orgUnitId(), end).stream().toList()),
					"TIMESHEET_RETURNED", Map.of("unit", unit, "period", period), "/attendance", key);
			default -> { }
		}
	}

	@ApplicationModuleListener
	void disputeChanged(TimesheetDisputeChanged e) {
		String date = e.workDate().format(DAY), key = "ts-dispute:" + e.disputeId() + ":" + e.action();
		if (e.action().equals("SUBMITTED")) {
			String name = employees.summary(e.employeeId()).fullName();
			send(e.tenantId(), usersOf(organizations.headAt(e.orgUnitId(), YearMonth.from(e.workDate()).atEndOfMonth()).stream().toList()),
					"TIMESHEET_DISPUTE_TODO", Map.of("name", name, "date", date), "/attendance", key);
		} else {
			send(e.tenantId(), usersOf(List.of(e.employeeId())), "TIMESHEET_DISPUTE_RESOLVED",
					Map.of("date", date, "outcome", e.action()), "/attendance", key);
		}
	}

	/** Minh bạch với nhân viên khi HR chỉnh log của mình; không nêu lý do hay giờ cụ thể. */
	@ApplicationModuleListener
	void punchAdjusted(AttendancePunchAdjusted e) {
		send(e.tenantId(), usersOf(List.of(e.employeeId())), "TIMESHEET_ADJUSTED",
				Map.of("date", e.workDate().format(DAY), "action", e.action()), "/attendance",
				"ts-adjust:" + e.employeeId() + ":" + e.workDate() + ":" + e.action() + ":" + e.occurredAt().toEpochMilli());
	}

	private void send(UUID tenantId, Collection<UUID> userIds, String template, Map<String, String> params, String path, String key) {
		for (UUID userId : new HashSet<>(userIds)) {
			try {
				notifications.notify(new NotificationCommand(tenantId, userId, template, params, Map.of("path", path), null, key + ":" + userId, null));
			} catch (RuntimeException ex) {
				log.warn("Không gửi được thông báo {} cho {}: {}", template, userId, ex.toString());
			}
		}
	}
	private List<UUID> usersOf(Collection<UUID> employeeIds) { return List.copyOf(users.usersOfEmployees(new HashSet<>(employeeIds)).values()); }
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
