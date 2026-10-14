package vn.crewlink.employee.internal.profile;

import vn.crewlink.employee.internal.access.EmployeeAccess;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class EmployeeService {

	private final EmployeeRepository employeeRepository;
	private final NationalIdCipher cipher;
	private final EmployeeMapper mapper;
	private final EmployeeAccess access;
	private final AuditTrail audit;

	EmployeeService(EmployeeRepository employeeRepository, EmployeeAccess access, NationalIdCipher cipher,
			EmployeeMapper mapper, AuditTrail audit) {
		this.employeeRepository = employeeRepository;
		this.access = access;
		this.cipher = cipher;
		this.mapper = mapper;
		this.audit = audit;
	}

	@Transactional
	EmployeeResponse createEmployee(CreateEmployeeRequest request) {
		access.requireCompany("EMPLOYEE_WRITE", request.tenantId());
		if (employeeRepository.existsByTenantIdAndCode(request.tenantId(), request.code())) {
			throw new IllegalArgumentException("Mã nhân viên đã tồn tại: " + request.code());
		}

		Employee employee = employeeRepository.save(new Employee(
				request.tenantId(),
				request.code(),
				request.fullName(),
				request.birthDate(),
				request.phone(),
				request.email(),
				request.avatarUrl(),
				request.hiredAt()));
		employee.updateIdentity(request.address(), cipher.encrypt(request.nationalId(), employee.getId()), true);
		audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE, employee.getId(), AuditActions.CREATED,
				Set.of("code", "fullName", "birthDate", "phone", "email", "avatarUrl", "hiredAt", "address", "nationalId"));

		return mapper.toResponse(employee, cipher.decrypt(employee.getNationalIdEnc(), employee.getId()));
	}

	@Transactional
	EmployeeResponse updateEmployee(UUID id, UpdateEmployeeRequest request) {
		access.requireEmployee("EMPLOYEE_WRITE", id);
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
		Set<String> changed = new HashSet<>();
		if (!Objects.equals(employee.getFullName(), request.fullName())) changed.add("fullName");
		if (!Objects.equals(employee.getBirthDate(), request.birthDate())) changed.add("birthDate");
		if (!Objects.equals(employee.getPhone(), request.phone())) changed.add("phone");
		if (!Objects.equals(employee.getEmail(), request.email())) changed.add("email");
		if (!Objects.equals(employee.getAvatarUrl(), request.avatarUrl())) changed.add("avatarUrl");
		if (!Objects.equals(employee.getAddress(), request.address())) changed.add("address");
		if (request.status() != null && !request.status().isBlank()
				&& !Objects.equals(employee.getStatus(), request.status())) changed.add("status");
		if (request.nationalId() != null) changed.add("nationalId");

		employee.updateProfile(
				request.fullName(),
				request.birthDate(),
				request.phone(),
				request.email(),
				request.avatarUrl(),
				request.status());

		employee.updateIdentity(request.address(), cipher.encrypt(request.nationalId(), employee.getId()), request.nationalId() != null);
		if (!changed.isEmpty()) audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE, id, AuditActions.UPDATED, changed);
		return mapper.toResponse(employee, cipher.decrypt(employee.getNationalIdEnc(), employee.getId()));
	}

	@Transactional(readOnly = true)
	List<EmployeeResponse> searchEmployees(UUID tenantId, String keyword, String status) {
		var visible = access.visibleIds("EMPLOYEE_READ");
		return employeeRepository.searchEmployees(tenantId, keyword, status).stream()
				.filter(e -> visible == null || visible.contains(e.getId()))
				.map(e -> mapper.toResponse(e, null))
				.toList();
	}

	@Transactional(readOnly = true)
	EmployeeResponse getEmployee(UUID id) {
		access.requireEmployee("EMPLOYEE_READ", id);
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
		return mapper.toResponse(employee, cipher.decrypt(employee.getNationalIdEnc(), employee.getId()));
	}

	@Transactional(readOnly = true)
	SocialVisibilityResponse getSocialVisibility(UUID id) {
		access.requireEmployee("EMPLOYEE_WRITE", id);
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
		return new SocialVisibilityResponse(employee.isSocialPhoneVisible(), employee.isSocialEmailVisible(),
				employee.isSocialBirthDateVisible());
	}

	@Transactional
	SocialVisibilityResponse updateSocialVisibility(UUID id, SocialVisibilityRequest request) {
		access.requireEmployee("EMPLOYEE_WRITE", id);
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
		Set<String> changed = new HashSet<>();
		if (employee.isSocialPhoneVisible() != request.phone()) changed.add("socialPhoneVisible");
		if (employee.isSocialEmailVisible() != request.email()) changed.add("socialEmailVisible");
		if (employee.isSocialBirthDateVisible() != request.birthDate()) changed.add("socialBirthDateVisible");
		employee.updateSocialVisibility(request.phone(), request.email(), request.birthDate());
		if (!changed.isEmpty()) audit.record(employee.getTenantId(), AuditEntityTypes.EMPLOYEE, id, AuditActions.UPDATED, changed);
		return new SocialVisibilityResponse(employee.isSocialPhoneVisible(), employee.isSocialEmailVisible(),
				employee.isSocialBirthDateVisible());
	}

}
