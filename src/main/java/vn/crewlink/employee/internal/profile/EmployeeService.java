package vn.crewlink.employee.internal.profile;

import vn.crewlink.employee.internal.access.EmployeeAccess;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class EmployeeService {

	private final EmployeeRepository employeeRepository;
	private final NationalIdCipher cipher;
	private final EmployeeMapper mapper;
	private final EmployeeAccess access;

	EmployeeService(EmployeeRepository employeeRepository, EmployeeAccess access, NationalIdCipher cipher, EmployeeMapper mapper) {
		this.employeeRepository = employeeRepository;
		this.access = access;
		this.cipher = cipher;
		this.mapper = mapper;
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

		return mapper.toResponse(employee, cipher.decrypt(employee.getNationalIdEnc(), employee.getId()));
	}

	@Transactional
	EmployeeResponse updateEmployee(UUID id, UpdateEmployeeRequest request) {
		access.requireEmployee("EMPLOYEE_WRITE", id);
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));

		employee.updateProfile(
				request.fullName(),
				request.birthDate(),
				request.phone(),
				request.email(),
				request.avatarUrl(),
				request.status());

		employee.updateIdentity(request.address(), cipher.encrypt(request.nationalId(), employee.getId()), request.nationalId() != null);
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

}
