package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_ADJUST;

@RestController
@RequestMapping("/api/attendance/tenants/{tenantId}")
class PunchAnomalyController {
	private final PunchAnomalyService anomalies;
	PunchAnomalyController(PunchAnomalyService anomalies) { this.anomalies = anomalies; }

	/** Tín hiệu chấm công đáng xem lại (tọa độ trùng, nhảy công trình); ADMIN/HR, phạm vi công ty, tối đa 32 ngày. Không trả tọa độ. */
	@GetMapping("/punches/anomalies")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_ADJUST + "')")
	List<PunchAnomalyService.Anomaly> anomalies(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(defaultValue = "10") int jumpMinutes) {
		return anomalies.report(tenantId, from, to, jumpMinutes);
	}
}
