package vn.crewlink.employee.internal.profile;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.CompanyMode;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.OrganizationQuery.Company;

/**
 * Công ty mặc định để mọi màn hình luôn có sẵn một công ty đang thao tác.
 * Đặt ở employee vì cần tenant của nhân viên; organization không được phụ thuộc ngược employee.
 */
@RestController
@RequestMapping("/api/me/company-context")
class CompanyContextController {

	/** source: EMPLOYEE (công ty của nhân viên) hoặc FIRST (công ty đầu tiên); company null khi chưa có công ty nào. */
	record CompanyContext(CompanyMode mode, String source, UUID companyId, String companyCode, String companyName) {}

	private final OrganizationQuery organizations;
	private final EmployeeQuery employees;

	CompanyContextController(OrganizationQuery organizations, EmployeeQuery employees) {
		this.organizations = organizations;
		this.employees = employees;
	}

	@GetMapping
	CompanyContext get(@AuthenticationPrincipal Jwt jwt) {
		CompanyMode mode = organizations.companyMode();
		if (mode == CompanyMode.MULTIPLE) {
			Optional<Company> own = employeeCompany(jwt);
			if (own.isPresent()) return response(mode, "EMPLOYEE", own.get());
		}
		return organizations.firstCompany()
				.map(c -> response(mode, "FIRST", c))
				.orElse(new CompanyContext(mode, "FIRST", null, null, null));
	}

	private Optional<Company> employeeCompany(Jwt jwt) {
		String employeeId = jwt == null ? null : jwt.getClaimAsString("employeeId");
		if (employeeId == null) return Optional.empty();
		try {
			return organizations.company(employees.summary(UUID.fromString(employeeId)).tenantId());
		} catch (IllegalArgumentException | NoSuchElementException ex) {
			return Optional.empty();
		}
	}

	private static CompanyContext response(CompanyMode mode, String source, Company c) {
		return new CompanyContext(mode, source, c.id(), c.code(), c.name());
	}
}
