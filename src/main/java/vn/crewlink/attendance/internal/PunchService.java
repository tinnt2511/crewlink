package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendanceIngest;
import vn.crewlink.attendance.AttendancePunchAccepted;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.PunchDeviceObserved;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.SettingService;

@Service
class PunchService implements AttendanceIngest {
	private final AttendancePunchRepository punches;
	private final AttendanceMonthClosureRepository closures;
	private final AttendanceMapper mapper;
	private final AttendanceAccess access;
	private final EmployeeQuery employees;
	private final OrganizationQuery organizations;
	private final SettingService settings;
	private final AuditTrail audit;
	private final AttendanceMonthGuard guard;
	private final ApplicationEventPublisher events;
	PunchService(AttendancePunchRepository punches, AttendanceMonthClosureRepository closures,
			AttendanceMapper mapper, AttendanceAccess access, EmployeeQuery employees,
			OrganizationQuery organizations, SettingService settings, AuditTrail audit, AttendanceMonthGuard guard,
			ApplicationEventPublisher events) {
		this.punches = punches; this.closures = closures; this.mapper = mapper;
		this.access = access; this.employees = employees; this.organizations = organizations;
		this.settings = settings; this.audit = audit; this.guard = guard;
		this.events = events;
	}
	@Transactional
	PunchView gps(UUID tenantId, GpsPunchRequest request) {
		UUID employeeId = access.employeeId(AttendancePermissions.ATTENDANCE_PUNCH);
		if (!employees.summary(employeeId).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		Instant now = Instant.now();
		return mapper.toView(save(new ExternalPunch(tenantId, employeeId, request.workSiteId(), "GPS",
				request.direction(), request.eventId(), now, request.latitude(), request.longitude(), request.deviceId(), null, null), access.userId()));
	}
	/**
	 * Chấm công trên web, tự chấm hoặc chấm hộ: không kiểm tra khoảng cách tới công trình, thời điểm lấy từ server,
	 * người thao tác luôn được ghi vào actor_user_id. Chấm hộ người khác cần ATTENDANCE_ADJUST trong phạm vi công ty.
	 */
	@Transactional
	PunchView web(UUID tenantId, WebPunchRequest request) {
		UUID own = access.optionalEmployeeId(AttendancePermissions.ATTENDANCE_PUNCH).orElse(null);
		UUID employeeId = request.employeeId() == null ? own : request.employeeId();
		if (employeeId == null) throw new AccessDeniedException("Tài khoản chưa liên kết nhân viên");
		if (!employeeId.equals(own)) access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		else access.employeeId(AttendancePermissions.ATTENDANCE_PUNCH);
		if (!employees.summary(employeeId).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		Instant now = Instant.now();
		UUID workSiteId = request.workSiteId();
		if (workSiteId == null) {
			ZoneId zone = ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
			workSiteId = employees.assignmentAt(employeeId, now.atZone(zone).toLocalDate()).workSiteId();
			if (workSiteId == null) throw new BusinessConflictException("Nhân viên chưa được điều động tới công trình nào");
		}
		return mapper.toView(save(new ExternalPunch(tenantId, employeeId, workSiteId, "WEB", request.direction(),
				request.eventId(), now, null, null, request.deviceId(), null, null), access.userId()));
	}
	/** Tự chấm bằng kênh đã được chứng thực bằng chứng vị trí (WIFI/QR): nhân viên từ JWT, thời điểm lấy từ server. */
	@Transactional
	PunchView selfService(UUID tenantId, String source, UUID workSiteId, String eventId, String direction, String deviceId, String wifiBssid, UUID kioskId) {
		UUID employeeId = access.employeeId(AttendancePermissions.ATTENDANCE_PUNCH);
		if (!employees.summary(employeeId).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		return mapper.toView(save(new ExternalPunch(tenantId, employeeId, workSiteId, source, direction, eventId, Instant.now(), null, null, deviceId, wifiBssid, kioskId), access.userId()));
	}
	@Override
	@Transactional
	public UUID ingest(ExternalPunch punch) {
		if (punch == null || punch.source() == null || punch.source().equals("GPS"))
			throw new IllegalArgumentException("Nguồn ngoài không được giả lập GPS tự chấm");
		return save(punch, null).getId();
	}
	private AttendancePunch save(ExternalPunch input, UUID actor) {
		if (input.tenantId() == null || input.employeeId() == null || input.workSiteId() == null
				|| input.externalEventId() == null || !input.externalEventId().matches("[A-Za-z0-9._:-]{1,150}")
				|| input.occurredAt() == null || input.source() == null || input.direction() == null
				|| !Set.of("GPS", "FACE", "WIFI", "QR", "DEVICE", "WEB").contains(input.source())
				|| !Set.of("IN", "OUT").contains(input.direction())
				|| input.deviceId() != null && !input.deviceId().matches("[A-Za-z0-9._:-]{8,100}")
				|| input.wifiBssid() != null && !input.wifiBssid().matches("([0-9a-f]{2}:){5}[0-9a-f]{2}")
				|| input.latitude() != null && input.latitude().abs().compareTo(BigDecimal.valueOf(90)) > 0
				|| input.longitude() != null && input.longitude().abs().compareTo(BigDecimal.valueOf(180)) > 0)
			throw new IllegalArgumentException("Sự kiện chấm công không hợp lệ");
		var existing = punches.findByTenantIdAndSourceAndExternalEventId(input.tenantId(), input.source(), input.externalEventId());
		if (existing.isPresent()) return matchingExisting(existing.get(), input);
		if (input.occurredAt().isAfter(Instant.now().plusSeconds(300))
				|| input.occurredAt().isBefore(Instant.now().minusSeconds(7 * 86400L)))
			throw new IllegalArgumentException("Thời điểm chấm công ngoài khoảng 7 ngày");
		ZoneId zone = ZoneId.of(settings.getTenantSetting(input.tenantId(), OrganizationSettings.COMPANY_TIMEZONE));
		LocalDate date = input.occurredAt().atZone(zone).toLocalDate();
		guard.lock(input.tenantId(), date);
		// Lần kiểm tra thứ hai nằm trong khóa tháng: hai request cùng event không thể cùng insert.
		existing = punches.findByTenantIdAndSourceAndExternalEventId(input.tenantId(), input.source(), input.externalEventId());
		if (existing.isPresent()) return matchingExisting(existing.get(), input);
		if (closures.existsByTenantIdAndYearAndMonth(input.tenantId(), date.getYear(), date.getMonthValue()))
			throw new BusinessConflictException("Tháng công đã chốt");
		var employee = employees.summary(input.employeeId());
		if (!employee.tenantId().equals(input.tenantId()) || !employee.status().equals("ACTIVE"))
			throw new AccessDeniedException("Nhân viên không hợp lệ trong tenant");
		var assignment = employees.assignmentAt(input.employeeId(), date);
		if (!input.workSiteId().equals(assignment.workSiteId()))
			throw new AccessDeniedException("Không đúng công trình điều động hiệu lực");
		var fence = organizations.workSiteFence(input.workSiteId());
		if (!fence.tenantId().equals(input.tenantId()) || !fence.status().equals("ACTIVE"))
			throw new AccessDeniedException("Công trình không hoạt động trong tenant");
		if (input.source().equals("GPS")) {
			if (input.latitude() == null || input.longitude() == null || fence.lat() == null || fence.lng() == null
					|| fence.radiusM() == null || fence.radiusM() <= 0)
				throw new BusinessConflictException("Công trình chưa cấu hình geofence");
			if (distanceMeters(input.latitude(), input.longitude(), fence.lat(), fence.lng()) > fence.radiusM())
				throw new AccessDeniedException("Vị trí ngoài geofence công trình");
		}
		AttendancePunch saved = punches.save(new AttendancePunch(input.tenantId(), input.employeeId(), input.workSiteId(),
				input.source(), input.direction(), input.externalEventId(), input.occurredAt(),
				input.latitude(), input.longitude(), actor, input.deviceId(), input.wifiBssid(), input.kioskId()));
		audit.record(input.tenantId(), AuditEntityTypes.ATTENDANCE_PUNCH, saved.getId(), AuditActions.CREATED,
				Set.of("employeeId", "workSiteId", "source", "direction", "occurredAt"));
		events.publishEvent(new AttendancePunchAccepted(input.tenantId(), saved.getId(), input.employeeId(), input.occurredAt()));
		// Chỉ công bố khi có thiết bị/kiosk; đồ thị chống chấm hộ không cần log không định danh được. Event này chỉ dùng nội bộ
		// (module graph), không đi qua webhook nên không làm tăng dữ liệu nhạy cảm gửi ra ngoài.
		if (input.deviceId() != null || input.kioskId() != null) events.publishEvent(new PunchDeviceObserved(input.tenantId(), saved.getId(), input.employeeId(),
				input.deviceId(), input.source(), input.wifiBssid(), input.kioskId(), input.occurredAt()));
		return saved;
	}
	private AttendancePunch matchingExisting(AttendancePunch old, ExternalPunch input) {
		if (!old.getEmployeeId().equals(input.employeeId()) || !old.getDirection().equals(input.direction())
				|| !old.getWorkSiteId().equals(input.workSiteId())
				|| !Set.of("GPS", "WIFI", "QR").contains(input.source()) && !old.getOccurredAt().equals(input.occurredAt())
				|| !sameDecimal(old.getLatitude(), input.latitude())
				|| !sameDecimal(old.getLongitude(), input.longitude()))
			throw new BusinessConflictException("Mã sự kiện đã dùng cho nội dung khác");
		return old;
	}
	private boolean sameDecimal(BigDecimal first, BigDecimal second) {
		return first == null && second == null || first != null && second != null && first.compareTo(second) == 0;
	}
	@Transactional(readOnly = true)
	java.util.List<PunchView> list(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		access.requireEmployee(AttendancePermissions.ATTENDANCE_READ, tenantId, employeeId, from, to);
		ZoneId zone = ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
		return punches.findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
				tenantId, from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant())
				.stream().filter(p -> p.getEmployeeId().equals(employeeId)).map(mapper::toView).toList();
	}
	private double distanceMeters(BigDecimal lat1, BigDecimal lon1, BigDecimal lat2, BigDecimal lon2) {
		double p1 = Math.toRadians(lat1.doubleValue()), p2 = Math.toRadians(lat2.doubleValue());
		double deltaP = p2 - p1, deltaL = Math.toRadians(lon2.doubleValue() - lon1.doubleValue());
		double a = Math.sin(deltaP / 2) * Math.sin(deltaP / 2)
				+ Math.cos(p1) * Math.cos(p2) * Math.sin(deltaL / 2) * Math.sin(deltaL / 2);
		return 6_371_000 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
	}
}
