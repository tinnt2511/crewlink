package vn.crewlink.employee.internal.dependent;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.internal.access.EmployeeAccess;
import vn.crewlink.employee.internal.profile.EmployeeRepository;
import vn.crewlink.employee.internal.profile.NationalIdCipher;

@Service
class DependentService {
	private final EmployeeDependentRepository dependents;
	private final EmployeeRepository employees;
	private final EmployeeAccess access;
	private final NationalIdCipher cipher;
	private final DependentMapper mapper;

	DependentService(EmployeeDependentRepository dependents, EmployeeRepository employees,
			EmployeeAccess access, NationalIdCipher cipher, DependentMapper mapper) {
		this.dependents = dependents;
		this.employees = employees;
		this.access = access;
		this.cipher = cipher;
		this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	List<DependentResponse> list(UUID employeeId, LocalDate atDate) {
		requireEmployee("EMPLOYEE_READ", employeeId);
		return dependents.findByEmployeeIdAndArchivedAtIsNullOrderByDeductionFromDesc(employeeId).stream()
				.filter(d -> atDate == null || (!d.getDeductionFrom().isAfter(atDate)
						&& (d.getDeductionTo() == null || d.getDeductionTo().isAfter(atDate))))
				.map(d -> mapper.toResponse(d, null, null)).toList();
	}

	@Transactional(readOnly = true)
	DependentResponse get(UUID employeeId, UUID dependentId) {
		requireEmployee("EMPLOYEE_READ", employeeId);
		return fullResponse(find(employeeId, dependentId));
	}

	@Transactional
	DependentResponse create(UUID employeeId, DependentRequest request) {
		requireEmployee("EMPLOYEE_WRITE", employeeId);
		validateDates(request);
		EmployeeDependent dependent = dependents.save(new EmployeeDependent(employeeId, request.fullName().trim(),
				request.relationship(), request.birthDate(), request.deductionFrom(), request.deductionTo()));
		dependent.updateIdentity(cipher.encrypt(request.identityNumber(), dependent.getId()),
				cipher.encrypt(request.taxCode(), dependent.getId()), true, true);
		return fullResponse(dependent);
	}

	@Transactional
	DependentResponse update(UUID employeeId, UUID dependentId, DependentRequest request) {
		requireEmployee("EMPLOYEE_WRITE", employeeId);
		validateDates(request);
		EmployeeDependent dependent = find(employeeId, dependentId);
		dependent.update(request.fullName().trim(), request.relationship(), request.birthDate(),
				request.deductionFrom(), request.deductionTo());
		dependent.updateIdentity(cipher.encrypt(request.identityNumber(), dependent.getId()),
				cipher.encrypt(request.taxCode(), dependent.getId()), request.identityNumber() != null, request.taxCode() != null);
		return fullResponse(dependent);
	}

	@Transactional
	void archive(UUID employeeId, UUID dependentId) {
		requireEmployee("EMPLOYEE_WRITE", employeeId);
		find(employeeId, dependentId).archive();
	}

	private void requireEmployee(String permission, UUID employeeId) {
		access.requireEmployee(permission, employeeId);
		if (!employees.existsById(employeeId)) throw new NoSuchElementException("Không tìm thấy nhân viên: " + employeeId);
	}

	private EmployeeDependent find(UUID employeeId, UUID dependentId) {
		return dependents.findByIdAndEmployeeIdAndArchivedAtIsNull(dependentId, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy người phụ thuộc: " + dependentId));
	}

	private void validateDates(DependentRequest request) {
		if (request.deductionTo() != null && !request.deductionTo().isAfter(request.deductionFrom())) {
			throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu giảm trừ");
		}
	}

	private DependentResponse fullResponse(EmployeeDependent dependent) {
		return mapper.toResponse(dependent,
				cipher.decrypt(dependent.getIdentityNumberEnc(), dependent.getId()),
				cipher.decrypt(dependent.getTaxCodeEnc(), dependent.getId()));
	}
}
