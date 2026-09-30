package vn.crewlink.employee.internal.profile;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class EmployeeService {

	private final EmployeeRepository employeeRepository;

	EmployeeService(EmployeeRepository employeeRepository) {
		this.employeeRepository = employeeRepository;
	}

	@Transactional
	EmployeeResponse createEmployee(CreateEmployeeRequest request) {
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

		return toResponse(employee);
	}

	@Transactional
	EmployeeResponse updateEmployee(UUID id, UpdateEmployeeRequest request) {
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));

		employee.updateProfile(
				request.fullName(),
				request.birthDate(),
				request.phone(),
				request.email(),
				request.avatarUrl(),
				request.status());

		Employee saved = employeeRepository.save(employee);
		return toResponse(saved);
	}

	@Transactional(readOnly = true)
	List<EmployeeResponse> searchEmployees(UUID tenantId, String keyword, String status) {
		return employeeRepository.searchEmployees(tenantId, keyword, status).stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	EmployeeResponse getEmployee(UUID id) {
		Employee employee = employeeRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
		return toResponse(employee);
	}

	private EmployeeResponse toResponse(Employee e) {
		return new EmployeeResponse(
				e.getId(),
				e.getTenantId(),
				e.getCode(),
				e.getFullName(),
				e.getBirthDate(),
				e.getPhone(),
				e.getEmail(),
				e.getAvatarUrl(),
				e.getHiredAt(),
				e.getTerminatedAt(),
				e.getStatus());
	}
}
