package vn.crewlink.employee;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

class CoreIssuesIntegrationTest extends AbstractIntegrationTest {
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private final UUID hr = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private UUID tenant, otherTenant, root, child, outside, level, position, employee, outsider, site;
	private String admin;
	private final LocalDate today = LocalDate.now();
	private record Login(UUID user, String token) {}

	@BeforeEach
	void seed() {
		tenant = tenant(); otherTenant = tenant();
		root = unit(tenant, null); child = unit(tenant, root); outside = unit(otherTenant, null);
		level = UUID.randomUUID(); position = UUID.randomUUID(); site = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels(id, code, name, rank) VALUES (?, ?, 'Level', 1)", level, level.toString());
		jdbc.update("INSERT INTO positions(id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Engineer', 1)", position, child, level);
		jdbc.update("INSERT INTO work_sites(id, tenant_id, name) VALUES (?, ?, 'Site')", site, tenant);
		employee = employee(tenant); outsider = employee(otherTenant);
		assign(employee, child, site, today.minusDays(5), null);
		admin = login("COMPANY", null, null).token();
	}

	@Test
	void legalDetailsAndTenantUpdatePersistAndValidate() {
		Map<String,Object> body = Map.of("name", "CrewLink Ltd", "taxCode", "0123456789", "address", "HCMC", "legalRepresentative", "Nguyen Van A");
		var result = call(HttpMethod.PUT, "/api/organizations/tenants/" + tenant, admin, body);
		assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(result.getBody()).containsEntry("taxCode", "0123456789");
		assertThat(jdbc.queryForObject("SELECT address FROM tenants WHERE id = ?", String.class, tenant)).isEqualTo("HCMC");
		assertThat(call(HttpMethod.GET, "/api/organizations/tenants/" + tenant, admin, null).getBody()).containsEntry("legalRepresentative", "Nguyen Van A");
		assertThat(call(HttpMethod.PUT, "/api/organizations/tenants/" + tenant, admin, Map.of("name", "")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.PUT, "/api/organizations/tenants/" + UUID.randomUUID(), admin, body).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.PUT, "/api/organizations/tenants/" + tenant, null, body).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(call(HttpMethod.PUT, "/api/organizations/tenants/" + tenant, readOnly(), body).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void identityIsEncryptedAndNeverReturnedInList() {
		var created = call(HttpMethod.POST, "/api/employees", admin, Map.of("tenantId", tenant, "code", "NEW", "fullName", "New Employee", "hiredAt", today.toString(), "address", "Hanoi", "nationalId", "012345678901"));
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		UUID id = UUID.fromString((String) created.getBody().get("id"));
		assertThat(created.getBody()).containsEntry("nationalId", "012345678901").containsEntry("address", "Hanoi");
		String encrypted = jdbc.queryForObject("SELECT national_id_enc FROM employees WHERE id = ?", String.class, id);
		assertThat(encrypted).startsWith("v1:").doesNotContain("012345678901");
		assertThat(call(HttpMethod.GET, "/api/employees/" + id, admin, null).getBody()).containsEntry("nationalId", "012345678901");
		assertThat(list(admin, tenant).stream().allMatch(e -> e.get("nationalId") == null)).isTrue();
		assertThat(call(HttpMethod.PUT, "/api/employees/" + id, admin, Map.of("fullName", "Renamed", "address", "Hue")).getBody()).containsEntry("nationalId", "012345678901");
		assertThat(call(HttpMethod.PUT, "/api/employees/" + id, admin, Map.of("fullName", "Renamed", "nationalId", "bad")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.PUT, "/api/employees/" + id, admin, Map.of("fullName", "Renamed", "nationalId", "")).getBody().get("nationalId")).isNull();
	}

	@Test
	void organizationScopeIncludesDescendantsAndBlocksOtherEmployeesAndWrites() {
		String token = login("ORG_UNIT", root, null).token();
		assertThat(list(token, null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
		assertThat(call(HttpMethod.GET, "/api/employees/" + employee, token, null).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(call(HttpMethod.GET, "/api/employees/" + outsider, token, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(call(HttpMethod.PUT, "/api/employees/" + outsider, token, Map.of("fullName", "No")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(call(HttpMethod.POST, "/api/employees", token, Map.of("tenantId", tenant, "code", "DENIED", "fullName", "No", "hiredAt", today.toString())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void companyWorksiteAndSelfScopesAreIsolated() {
		assertThat(list(login("COMPANY", tenant, null).token(), null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
		assertThat(list(login("WORK_SITE", site, null).token(), null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
		assertThat(list(login("SELF", null, outsider).token(), null)).extracting(e -> e.get("id")).containsExactly(outsider.toString());
		assertThat(list(login("UNKNOWN", null, employee).token(), null)).isEmpty();
	}

	@Test
	void expiredAndFutureAssignmentsDoNotExposeEmployees() {
		UUID expired = employee(tenant), future = employee(tenant);
		assign(expired, child, site, today.minusDays(10), today);
		assign(future, child, site, today.plusDays(1), null);
		assertThat(list(login("ORG_UNIT", root, null).token(), null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
	}

	@Test
	void expiredAndFutureRoleGrantsDoNotSurviveFreshOrExistingJwt() {
		Login login = login("COMPANY", null, null);
		jdbc.update("UPDATE role_assignments SET valid_to = ? WHERE user_id = ?", today, login.user());
		assertThat(list(login.token(), null)).isEmpty();
		jdbc.update("UPDATE role_assignments SET valid_to = NULL, valid_from = ? WHERE user_id = ?", today.plusDays(1), login.user());
		assertThat(list(login.token(), null)).isEmpty();
		var fresh = rest.postForEntity("/api/auth/login", Map.of("phone", phone(login.user()), "password", "Test-password"), Map.class);
		assertThat(call(HttpMethod.GET, "/api/employees/" + employee, (String) fresh.getBody().get("accessToken"), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void unrelatedPermissionsCannotWidenScope() {
		Login login = login("SELF", null, employee);
		UUID role = UUID.randomUUID();
		jdbc.update("INSERT INTO roles(id, code, name) VALUES (?, ?, 'Other')", role, role.toString());
		jdbc.update("INSERT INTO role_permissions(role_id, permission_id) SELECT ?, id FROM permissions WHERE code = 'WORKSITE_READ'", role);
		grant(login.user(), role, "COMPANY", null);
		assertThat(list(login.token(), null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
	}

	@Test
	void reassignmentRejectsOutOfScopeDestination() {
		String token = login("ORG_UNIT", root, null).token();
		UUID sibling = unit(tenant, null);
		assertThat(call(HttpMethod.POST, "/api/employees/" + employee + "/assignments", token,
				Map.of("orgUnitId", sibling, "positionId", position, "assignmentType", "PRIMARY", "effectiveFrom", today.toString())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM employee_assignments WHERE employee_id = ?", Integer.class, employee)).isEqualTo(1);
	}

	@Test
	void catalogCrudAndStaffingRespectEffectiveDates() {
		var created = call(HttpMethod.POST, "/api/employees/positions/job-levels", admin, Map.of("code", "L-" + UUID.randomUUID(), "name", "Senior", "rank", 3));
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String id = (String) created.getBody().get("id");
		assertThat(call(HttpMethod.PUT, "/api/employees/positions/job-levels/" + id, admin, Map.of("code", created.getBody().get("code"), "name", "Lead", "rank", 4)).getBody()).containsEntry("rank", 4);
		assertThat(call(HttpMethod.DELETE, "/api/employees/positions/job-levels/" + id, admin, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(call(HttpMethod.DELETE, "/api/employees/positions/job-levels/" + level, admin, null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		var p = call(HttpMethod.POST, "/api/employees/positions", admin, Map.of("orgUnitId", child, "jobLevelId", level, "title", "Vacant", "headcount", 2));
		assertThat(p.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String pId = (String) p.getBody().get("id");
		assertThat(call(HttpMethod.GET, "/api/employees/positions/" + pId + "/staffing", admin, null).getBody()).containsEntry("vacant", 2).containsEntry("occupied", 0);
		assertThat(call(HttpMethod.PUT, "/api/employees/positions/" + pId, admin, Map.of("jobLevelId", level, "title", "Changed", "headcount", 3)).getBody()).containsEntry("headcount", 3);
		assertThat(call(HttpMethod.GET, "/api/employees/positions/" + pId, admin, null).getBody()).containsEntry("title", "Changed");
		assertThat(call(HttpMethod.DELETE, "/api/employees/positions/" + pId, admin, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(call(HttpMethod.DELETE, "/api/employees/positions/" + position, admin, null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		UUID future = employee(tenant); assign(future, child, site, today.plusDays(1), null);
		assertThat(call(HttpMethod.GET, "/api/employees/positions/" + position + "/staffing", admin, null).getBody()).containsEntry("occupied", 1).containsEntry("overstaffed", 0);
		assertThat(call(HttpMethod.GET, "/api/employees/positions/" + position + "/staffing?atDate=" + today.plusDays(1), admin, null).getBody()).containsEntry("occupied", 2).containsEntry("overstaffed", 1);
	}

	@Test
	void catalogErrorsAndScopedAccess() {
		String path = "/api/employees/positions";
		Map<String,Object> invalid = Map.of("orgUnitId", child, "jobLevelId", level, "title", "Bad", "headcount", 0);
		assertThat(call(HttpMethod.POST, path, admin, invalid).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.GET, path + "/" + UUID.randomUUID(), admin, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.GET, path + "/" + position, null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(call(HttpMethod.DELETE, path + "/" + position, readOnly(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(call(HttpMethod.GET, path + "/" + position, login("ORG_UNIT", outside, null).token(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(call(HttpMethod.POST, path + "/job-levels", admin, Map.of("code", "Bad", "name", "Bad", "rank", -1)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void geofenceValidationReturnsBadRequest() {
		assertThat(call(HttpMethod.POST, "/api/organizations/worksites", admin, Map.of("tenantId", tenant, "name", "Bad", "lat", 91, "lng", 181, "radiusM", 0)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void futureOrganizationVersionDoesNotReplaceCurrentListOrGrantAccessEarly() {
		UUID futureChild = unit(tenant, null);
		jdbc.update("UPDATE org_unit_versions SET effective_to = ? WHERE org_unit_id = ?", today.plusDays(1), futureChild);
		jdbc.update("INSERT INTO org_unit_versions(id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, 'Future name', ?)", UUID.randomUUID(), futureChild, root, today.plusDays(1));
		UUID futureEmployee = employee(tenant); assign(futureEmployee, futureChild, site, today.minusDays(1), null);
		assertThat(list(login("ORG_UNIT", root, null).token(), null)).extracting(e -> e.get("id")).containsExactly(employee.toString());
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(admin);
		var response = rest.exchange("/api/organizations/units?tenantId=" + tenant, HttpMethod.GET, new HttpEntity<>(headers), List.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map<String,Object>>) response.getBody()).filteredOn(e -> e.get("id").equals(futureChild.toString()))
				.extracting(e -> e.get("name")).containsExactly("Unit");
	}

	@Test
	void scopedWriterCannotReparentOrganizationToExpandEmployeeAccess() {
		String scoped = login("ORG_UNIT", root, null).token();
		assertThat(call(HttpMethod.POST, "/api/organizations/units/" + outside + "/version", scoped,
				Map.of("parentId", root, "name", "Hijack", "effectiveFrom", today.toString())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(call(HttpMethod.PUT, "/api/organizations/tenants/" + otherTenant, login("COMPANY", tenant, null).token(),
				Map.of("name", "No")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	private UUID tenant() {
		UUID id = UUID.randomUUID(); jdbc.update("INSERT INTO tenants(id, code, name) VALUES (?, ?, 'Tenant')", id, id.toString()); return id;
	}
	private UUID unit(UUID company, UUID parent) {
		UUID id = UUID.randomUUID(); jdbc.update("INSERT INTO org_units(id, tenant_id, code) VALUES (?, ?, ?)", id, company, id.toString());
		jdbc.update("INSERT INTO org_unit_versions(id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, 'Unit', ?)", UUID.randomUUID(), id, parent, today.minusYears(1)); return id;
	}
	private UUID employee(UUID company) {
		UUID id = UUID.randomUUID(); jdbc.update("INSERT INTO employees(id, tenant_id, code, full_name) VALUES (?, ?, ?, 'Employee')", id, company, id.toString()); return id;
	}
	private void assign(UUID id, UUID unit, UUID worksite, LocalDate from, LocalDate to) {
		jdbc.update("INSERT INTO employee_assignments(id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from, effective_to) VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?, ?)", UUID.randomUUID(), id, unit, position, worksite, from, to);
	}
	private Login login(String type, UUID scope, UUID employeeId) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO users(id, phone, password_hash, employee_id) VALUES (?, ?, ?, ?)", id, phone(id), passwords.encode("Test-password"), employeeId);
		grant(id, hr, type, scope);
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone(id), "password", "Test-password"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return new Login(id, (String) response.getBody().get("accessToken"));
	}
	private String phone(UUID id) { return "09" + Long.toUnsignedString(id.getLeastSignificantBits()); }
	private void grant(UUID user, UUID role, String type, UUID scope) {
		jdbc.update("INSERT INTO role_assignments(id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), user, role, type, scope, today.minusDays(1));
	}
	private String readOnly() {
		Login login = login("COMPANY", null, null);
		jdbc.update("UPDATE role_assignments SET role_id = '00000000-0000-0000-0001-000000000004' WHERE user_id = ?", login.user());
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone(login.user()), "password", "Test-password"), Map.class);
		return (String) response.getBody().get("accessToken");
	}
	private ResponseEntity<Map> call(HttpMethod method, String path, String token, Object body) {
		HttpHeaders headers = new HttpHeaders(); if (token != null) headers.setBearerAuth(token);
		return rest.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
	}
	@SuppressWarnings("unchecked")
	private List<Map<String,Object>> list(String token, UUID company) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token);
		var result = rest.exchange("/api/employees" + (company == null ? "" : "?tenantId=" + company), HttpMethod.GET, new HttpEntity<>(headers), List.class);
		assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK); return result.getBody();
	}
}
