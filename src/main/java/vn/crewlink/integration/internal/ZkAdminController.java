package vn.crewlink.integration.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.integration.IntegrationPermissions;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.platform.BusinessConflictException;

/** Quản trị máy chấm công ZKTeco, bảng PIN → nhân viên và log thô đã nhận. */
@RestController
@RequestMapping("/api/integrations/tenants/{tenantId}/zk")
class ZkAdminController {
	record DeviceRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{4,60}") String serialNumber, @NotBlank @Size(max = 255) String name,
			@NotNull UUID workSiteId, @NotBlank @Pattern(regexp = "STATUS|AUTO_TOGGLE") String directionMode,
			@Size(max = 60) String timezone, @Size(max = 500) String allowedIps) {}
	record DeviceUpdate(@NotBlank @Size(max = 255) String name, @NotBlank @Pattern(regexp = "STATUS|AUTO_TOGGLE") String directionMode,
			@Size(max = 60) String timezone, @Size(max = 500) String allowedIps, boolean enabled) {}
	record DeviceView(UUID id, String serialNumber, String name, UUID workSiteId, String directionMode, String timezone,
			String allowedIps, boolean enabled, boolean online, Instant lastSeenAt, Instant lastAttlogAt) {}
	record PinRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String pin, @NotNull UUID employeeId) {}
	record PinView(String pin, UUID employeeId) {}
	record EventView(UUID id, UUID deviceId, String pin, Instant occurredAt, int statusCode, int verifyMode, UUID employeeId,
			UUID punchId, String result, String detail) {}
	record ReprocessResult(int accepted) {}

	private final ZkDeviceRepository devices;
	private final ZkPinRepository pins;
	private final ZkEventRepository events;
	private final ZkReceiverService receiver;
	private final DataScopeService scopes;
	private final OrganizationQuery organizations;
	private final EmployeeQuery employees;
	private final AuditTrail audit;
	ZkAdminController(ZkDeviceRepository devices, ZkPinRepository pins, ZkEventRepository events, ZkReceiverService receiver,
			DataScopeService scopes, OrganizationQuery organizations, EmployeeQuery employees, AuditTrail audit) {
		this.devices = devices; this.pins = pins; this.events = events; this.receiver = receiver; this.scopes = scopes;
		this.organizations = organizations; this.employees = employees; this.audit = audit;
	}

	@GetMapping("/devices")
	@PreAuthorize("hasAuthority('INTEGRATION_MANAGE')")
	@Transactional(readOnly = true)
	List<DeviceView> devices(@PathVariable UUID tenantId) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		return devices.findByTenantIdOrderByName(tenantId).stream().map(this::view).toList();
	}

	@PostMapping("/devices")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('INTEGRATION_MANAGE')")
	@Transactional
	DeviceView create(@PathVariable UUID tenantId, @Valid @RequestBody DeviceRequest request) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		validate(request.timezone(), request.allowedIps());
		if (!organizations.tenantOfWorkSite(request.workSiteId()).equals(tenantId)) throw new NoSuchElementException("Không tìm thấy công trình trong công ty");
		if (devices.findBySerialNumber(request.serialNumber()).isPresent()) throw new BusinessConflictException("Số serial đã được đăng ký");
		ZkDevice saved = devices.save(new ZkDevice(tenantId, request.serialNumber(), request.name(), request.workSiteId(),
				request.directionMode(), request.timezone(), request.allowedIps()));
		audit.record(tenantId, AuditEntityTypes.ZK_DEVICE, saved.getId(), AuditActions.CREATED, Set.of("serialNumber", "name", "workSiteId", "directionMode", "allowedIps"));
		return view(saved);
	}

	@PutMapping("/devices/{id}")
	@PreAuthorize("hasAuthority('INTEGRATION_MANAGE')")
	@Transactional
	DeviceView update(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody DeviceUpdate request) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		validate(request.timezone(), request.allowedIps());
		ZkDevice device = devices.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy máy chấm công"));
		device.update(request.name(), request.directionMode(), request.timezone(), request.allowedIps(), request.enabled());
		audit.record(tenantId, AuditEntityTypes.ZK_DEVICE, id, AuditActions.UPDATED, Set.of("name", "directionMode", "timezone", "allowedIps", "enabled"));
		return view(device);
	}

	@GetMapping("/pins")
	@PreAuthorize("hasAuthority('INTEGRATION_INGEST')")
	@Transactional(readOnly = true)
	List<PinView> pins(@PathVariable UUID tenantId) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		return pins.findByTenantIdOrderByPin(tenantId).stream().map(p -> new PinView(p.getPin(), p.getEmployeeId())).toList();
	}

	@PostMapping("/pins")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('INTEGRATION_INGEST')")
	@Transactional
	PinView mapPin(@PathVariable UUID tenantId, @Valid @RequestBody PinRequest request) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		if (!employees.summary(request.employeeId()).tenantId().equals(tenantId)) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
		ZkPin pin = pins.findByTenantIdAndPin(tenantId, request.pin()).map(p -> { p.rebind(request.employeeId()); return p; })
				.orElseGet(() -> pins.save(new ZkPin(tenantId, request.pin(), request.employeeId())));
		audit.record(tenantId, AuditEntityTypes.ZK_PIN, pin.getId(), AuditActions.MAPPED, Set.of("pin", "employeeId"));
		return new PinView(pin.getPin(), pin.getEmployeeId());
	}

	@DeleteMapping("/pins/{pin}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('INTEGRATION_INGEST')")
	@Transactional
	void unmapPin(@PathVariable UUID tenantId, @PathVariable String pin) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		pins.deleteByTenantIdAndPin(tenantId, pin);
	}

	/** Log thô đã nhận, mới nhất trước; lọc theo kết quả để HR thấy log chưa ghép PIN hoặc bị từ chối. */
	@GetMapping("/events")
	@PreAuthorize("hasAuthority('INTEGRATION_INGEST')")
	@Transactional(readOnly = true)
	List<EventView> events(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) @Pattern(regexp = "ACCEPTED|UNMATCHED|REJECTED") String result) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		ZoneId zone = ZoneId.of("UTC");
		Instant start = from.minusDays(1).atStartOfDay(zone).toInstant(), end = to.plusDays(2).atStartOfDay(zone).toInstant();
		var page = PageRequest.of(0, 300);
		var rows = result == null ? events.findByTenantIdAndOccurredAtBetweenOrderByOccurredAtDesc(tenantId, start, end, page)
				: events.findByTenantIdAndResultAndOccurredAtBetweenOrderByOccurredAtDesc(tenantId, result, start, end, page);
		return rows.stream().map(e -> new EventView(e.getId(), e.getDeviceId(), e.getPin(), e.getOccurredAt(), e.getStatusCode(),
				e.getVerifyMode(), e.getEmployeeId(), e.getPunchId(), e.getResult(), e.getDetail())).toList();
	}

	@PostMapping("/events/reprocess")
	@PreAuthorize("hasAuthority('INTEGRATION_INGEST')")
	ReprocessResult reprocess(@PathVariable UUID tenantId) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		return new ReprocessResult(receiver.reprocessUnmatched(tenantId));
	}

	private void validate(String timezone, String allowedIps) {
		if (timezone != null && !timezone.isBlank()) {
			try { ZoneId.of(timezone.trim()); } catch (java.time.DateTimeException ex) { throw new IllegalArgumentException("Múi giờ không hợp lệ"); }
		}
		if (!IpAllowList.isValid(allowedIps)) throw new IllegalArgumentException("Danh sách IP cho phép không hợp lệ");
	}
	private DeviceView view(ZkDevice d) {
		return new DeviceView(d.getId(), d.getSerialNumber(), d.getName(), d.getWorkSiteId(), d.getDirectionMode(), d.getTimezone(),
				d.getAllowedIps(), d.isEnabled(), ZkReceiverService.online(d), d.getLastSeenAt(), d.getLastAttlogAt());
	}
}
