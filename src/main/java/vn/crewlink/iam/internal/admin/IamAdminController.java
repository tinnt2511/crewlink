package vn.crewlink.iam.internal.admin;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.iam.internal.role.Permission;
import vn.crewlink.iam.internal.role.PermissionRepository;
import vn.crewlink.iam.internal.role.Role;
import vn.crewlink.iam.internal.role.RoleAssignment;
import vn.crewlink.iam.internal.role.RoleAssignmentRepository;
import vn.crewlink.iam.internal.role.RoleRepository;
import vn.crewlink.iam.internal.auth.RefreshTokenReuseGuard;
import vn.crewlink.iam.internal.user.User;
import vn.crewlink.iam.internal.user.UserRepository;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.Roles;
import vn.crewlink.platform.BusinessConflictException;
import static vn.crewlink.iam.IamPermissions.IAM_ADMIN;

@RestController
@RequestMapping("/api/iam/admin")
class IamAdminController {
	private final UserRepository users;
	private final RoleRepository roles;
	private final PermissionRepository permissionRepository;
	private final RoleAssignmentRepository assignments;
	private final PasswordEncoder passwordEncoder;
	private final DataScopeService scopes;
	private final JdbcTemplate jdbc;
	private final RefreshTokenReuseGuard refreshTokenReuseGuard;
	IamAdminController(UserRepository users, RoleRepository roles, PermissionRepository permissionRepository, RoleAssignmentRepository assignments, PasswordEncoder passwordEncoder, DataScopeService scopes, JdbcTemplate jdbc, RefreshTokenReuseGuard refreshTokenReuseGuard) {
		this.users = users; this.roles = roles; this.permissionRepository = permissionRepository; this.assignments = assignments; this.passwordEncoder = passwordEncoder;
		this.scopes = scopes;
		this.jdbc = jdbc;
		this.refreshTokenReuseGuard = refreshTokenReuseGuard;
	}
	record UserView(UUID id, UUID employeeId, String phone, String status, List<String> roleNames) {}
	record EmployeeLinkRequest(@NotNull UUID employeeId) {}
	record EmployeeLinkView(UUID userId, UUID employeeId) {}
	record CreateUserRequest(UUID employeeId, @NotBlank @Pattern(regexp = "[0-9+() -]{8,30}") String phone,
			@NotBlank @Size(min = 12, max = 200) String password) {}
	record PasswordRequest(@NotBlank @Size(min = 12, max = 200) String password) {}
	record StatusRequest(@NotBlank String status) {}
	record CreateRoleRequest(@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,49}") String code, @NotBlank @Size(max = 200) String name) {}
	record RolePermissionsRequest(@NotNull Set<@NotBlank String> permissionCodes) {}
	record AssignmentRequest(@NotNull UUID roleId, @NotBlank @Pattern(regexp = "SELF|ORG_UNIT|WORK_SITE|COMPANY") String scopeType,
		UUID scopeId, @NotNull LocalDate validFrom) {}
	record AssignmentView(UUID id, UUID userId, UUID roleId, String scopeType, UUID scopeId, LocalDate validFrom, LocalDate validTo) {}

	@GetMapping("/scopes")
	@PreAuthorize("isAuthenticated()")
	List<DataScopeService.Grant> currentScopes(@org.springframework.web.bind.annotation.RequestParam String permission) {
		if (permission == null || !permission.matches("[A-Z][A-Z0-9_]{1,99}")) throw new IllegalArgumentException("Permission không hợp lệ");
		return scopes.grants(permission);
	}

	@GetMapping("/users")
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	List<UserView> users() { return users.findAll().stream().map(this::userView).toList(); }
	@PostMapping("/users")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	UserView create(@Valid @RequestBody CreateUserRequest request) {
		User user = users.save(new User(request.employeeId(), request.phone(), passwordEncoder.encode(request.password())));
		return userView(user);
	}
	@PutMapping("/users/{id}/status")
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	UserView status(@PathVariable UUID id, @Valid @RequestBody StatusRequest request) {
		User user = users.findById(id).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy user"));
		user.changeStatus(request.status()); return userView(user);
	}
	@PutMapping("/users/{id}/password")
	@Transactional
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	UserView password(@PathVariable UUID id, @Valid @RequestBody PasswordRequest request) {
		User user = users.findById(id).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy user"));
		user.changePasswordHash(passwordEncoder.encode(request.password()));
		users.save(user);
		refreshTokenReuseGuard.revokeAllActiveTokens(id);
		return userView(user);
	}
	@PutMapping("/users/{id}/employee")
	@Transactional
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	EmployeeLinkView linkEmployee(@PathVariable UUID id, @Valid @RequestBody EmployeeLinkRequest request) {
		User user = users.findById(id).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy user"));
		boolean employeeExists = Boolean.TRUE.equals(jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM employees WHERE id = ?)", Boolean.class, request.employeeId()));
		if (!employeeExists) throw new java.util.NoSuchElementException("Không tìm thấy nhân viên");
		if (!request.employeeId().equals(user.getEmployeeId())
				&& users.existsByEmployeeIdAndIdNot(request.employeeId(), id)) {
			throw new BusinessConflictException("Nhân viên này đã được liên kết với tài khoản khác");
		}
		user.changeEmployeeId(request.employeeId());
		users.save(user);
		return new EmployeeLinkView(user.getId(), user.getEmployeeId());
	}
	@DeleteMapping("/users/{id}/employee")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	void unlinkEmployee(@PathVariable UUID id) {
		User user = users.findById(id).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy user"));
		user.changeEmployeeId(null);
		users.save(user);
	}
	@GetMapping("/roles")
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	List<Role> roles() { return roles.findAll(); }
	@PostMapping("/roles")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	Role createRole(@Valid @RequestBody CreateRoleRequest request) {
		if (roles.findByCode(request.code()).isPresent()) throw new IllegalArgumentException("Role code đã tồn tại");
		return roles.save(new Role(request.code(), request.name()));
	}
	@GetMapping("/permissions")
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	List<Permission> permissions() { return permissionRepository.findAll(); }
	@PutMapping("/roles/{id}/permissions")
	@Transactional
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	Role setRolePermissions(@PathVariable UUID id, @Valid @RequestBody RolePermissionsRequest request) {
		Role role = roles.findById(id).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy role"));
		if (Roles.ADMIN.equals(role.getCode()) && !request.permissionCodes().contains(IAM_ADMIN))
			throw new IllegalArgumentException("Không thể gỡ " + IAM_ADMIN + " khỏi role " + Roles.ADMIN);
		List<Permission> found = permissionRepository.findByCodeIn(request.permissionCodes());
		if (found.size() != request.permissionCodes().size()) throw new IllegalArgumentException("Có permission không tồn tại");
		role.replacePermissions(new java.util.HashSet<>(found));
		return roles.save(role);
	}
	@GetMapping("/users/{userId}/assignments")
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	List<AssignmentView> assignments(@PathVariable UUID userId) { return assignments.findByUserId(userId).stream().map(this::view).toList(); }
	@PostMapping("/users/{userId}/assignments")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	AssignmentView assign(@PathVariable UUID userId, @Valid @RequestBody AssignmentRequest request) {
		users.findById(userId).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy user"));
		roles.findById(request.roleId()).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy role"));
		boolean needsScopeId = "ORG_UNIT".equals(request.scopeType()) || "WORK_SITE".equals(request.scopeType());
		if (needsScopeId && request.scopeId() == null) throw new IllegalArgumentException("Phạm vi này cần chọn đơn vị hoặc địa điểm");
		return view(assignments.save(new RoleAssignment(userId, request.roleId(), request.scopeType(), "SELF".equals(request.scopeType()) ? null : request.scopeId(), request.validFrom())));
	}
	@DeleteMapping("/users/{userId}/assignments/{assignmentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + IAM_ADMIN + "')")
	void revoke(@PathVariable UUID userId, @PathVariable UUID assignmentId) {
		RoleAssignment assignment = assignments.findById(assignmentId).orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy role assignment"));
		if (!assignment.getUserId().equals(userId)) throw new org.springframework.security.access.AccessDeniedException("Assignment không thuộc user");
		LocalDate today = LocalDate.now();
		LocalDate revokeDate = today.isAfter(assignment.getValidFrom()) ? today : assignment.getValidFrom().plusDays(1);
		assignment.revoke(revokeDate); assignments.save(assignment);
	}
	private AssignmentView view(RoleAssignment a) { return new AssignmentView(a.getId(), a.getUserId(), a.getRoleId(), a.getScopeType(), a.getScopeId(), a.getValidFrom(), a.getValidTo()); }
	private UserView userView(User user) {
		List<UUID> roleIds = assignments.findActiveByUserId(user.getId()).stream().map(RoleAssignment::getRoleId).distinct().toList();
		List<String> roleNames = roles.findAllById(roleIds).stream().map(Role::getName).sorted().toList();
		return new UserView(user.getId(), user.getEmployeeId(), user.getPhone(), user.getStatus(), roleNames);
	}
}
