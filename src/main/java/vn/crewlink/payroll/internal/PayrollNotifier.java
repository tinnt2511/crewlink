package vn.crewlink.payroll.internal;

import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.payroll.PayrollRunLocked;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

/** Báo nhân viên khi phiếu lương đã duyệt (mẫu `PAYSLIP_READY`); không mang số tiền vì mail/push đi ra ngoài hệ thống. */
@Component
class PayrollNotifier {
	private static final Logger log = LoggerFactory.getLogger(PayrollNotifier.class);
	private final NotificationService notifications;
	private final UserDirectory users;
	PayrollNotifier(NotificationService notifications, UserDirectory users) { this.notifications = notifications; this.users = users; }

	@ApplicationModuleListener
	void payrollLocked(PayrollRunLocked e) {
		for (UUID userId : users.usersOfEmployees(e.employeeIds()).values()) {
			try {
				notifications.notify(new NotificationCommand(e.tenantId(), userId, "PAYSLIP_READY", Map.of("period", e.month() + "/" + e.year()),
						Map.of("path", "/payslips"), null, "payroll:" + e.runId() + ":" + userId, null));
			} catch (RuntimeException ex) {
				log.warn("Không gửi được thông báo phiếu lương cho {}: {}", userId, ex.toString());
			}
		}
	}
}
