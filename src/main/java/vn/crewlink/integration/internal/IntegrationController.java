package vn.crewlink.integration.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.crewlink.attendance.AttendanceIngest;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.integration.IntegrationPermissions;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.SettingService;
import static vn.crewlink.integration.IntegrationPermissions.INTEGRATION_EXPORT;
import static vn.crewlink.integration.IntegrationPermissions.INTEGRATION_INGEST;

@RestController
@RequestMapping("/api/integrations/tenants/{tenantId}")
class IntegrationController {
	private final AttendanceIngest attendance;
	private final ExcelPunchService excel;
	private final DataScopeService scopes;
	private final SettingService settings;
	IntegrationController(AttendanceIngest attendance, ExcelPunchService excel, DataScopeService scopes,
			SettingService settings) {
		this.attendance = attendance; this.excel = excel; this.scopes = scopes; this.settings = settings;
	}
	record PunchInput(@NotNull UUID employeeId, @NotNull UUID workSiteId, @NotBlank String source,
			@NotBlank String direction, @NotBlank String externalEventId, @NotNull Instant occurredAt,
			BigDecimal latitude, BigDecimal longitude) {}
	record PunchResult(UUID id) {}
	@PostMapping("/attendance/events")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + INTEGRATION_INGEST + "')")
	PunchResult ingest(@PathVariable UUID tenantId, @Valid @RequestBody PunchInput input) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		return new PunchResult(attendance.ingest(new AttendanceIngest.ExternalPunch(tenantId, input.employeeId(),
				input.workSiteId(), input.source(), input.direction(), input.externalEventId(), input.occurredAt(),
				input.latitude(), input.longitude())));
	}
	@PostMapping(value = "/attendance/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('" + INTEGRATION_INGEST + "')")
	List<PunchResult> importExcel(@PathVariable UUID tenantId, @RequestPart("file") MultipartFile file) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_INGEST, tenantId);
		return excel.importPunches(tenantId, file).stream().map(PunchResult::new).toList();
	}
	@GetMapping("/attendance/export")
	@PreAuthorize("hasAuthority('" + INTEGRATION_EXPORT + "')")
	ResponseEntity<byte[]> exportExcel(@PathVariable UUID tenantId, @RequestParam LocalDate from,
			@RequestParam LocalDate to) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_EXPORT, tenantId);
		ZoneId zone = ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
		byte[] bytes = excel.exportPunches(tenantId, from.atStartOfDay(zone).toInstant(),
				to.plusDays(1).atStartOfDay(zone).toInstant());
		return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,
				"attachment; filename=attendance-" + from + "-" + to + ".xlsx")
				.contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
				.body(bytes);
	}
}
