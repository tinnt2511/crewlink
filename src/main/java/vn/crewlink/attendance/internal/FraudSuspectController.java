package vn.crewlink.attendance.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_AUDIT;

@RestController
@RequestMapping("/api/attendance/tenants/{tenantId}/fraud-suspects")
class FraudSuspectController {
	private final FraudSuspectService service;
	FraudSuspectController(FraudSuspectService service) { this.service = service; }

	/** Nghi vấn chấm hộ/dùng chung thiết bị do job đồ thị đêm sinh ra, điểm rủi ro cao trước; lọc theo trạng thái nếu cần. */
	@GetMapping
	@PreAuthorize("hasAuthority('" + ATTENDANCE_AUDIT + "')")
	List<FraudSuspectService.SuspectView> list(@PathVariable UUID tenantId, @RequestParam(required = false) String status) { return service.list(tenantId, status); }

	/** HR/tổ trưởng xử lý xong ({@code RESOLVED}) hoặc bỏ qua ({@code DISMISSED}) kèm ghi chú; nghi vấn đã đóng không mở lại. */
	@PostMapping("/{id}/resolve")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_AUDIT + "')")
	FraudSuspectService.SuspectView resolve(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody ResolveRequest request) {
		return service.resolve(tenantId, id, request.status(), request.note());
	}
	record ResolveRequest(@NotBlank @Pattern(regexp = "RESOLVED|DISMISSED") String status, @Size(max = 500) String note) {}
}
