package vn.crewlink.salary.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.salary.SalaryRecordView;
import static vn.crewlink.salary.SalaryPermissions.SALARY_READ;

@RestController
@RequestMapping("/api/salary/tenants/{tenantId}/current")
class SalaryOverviewController {
	private final SalaryService service;
	SalaryOverviewController(SalaryService service) { this.service = service; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + SALARY_READ + "')")
	List<SalaryRecordView> current(@PathVariable UUID tenantId) { return service.current(tenantId); }
}
