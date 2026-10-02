package vn.crewlink.employee.internal.emergency;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.EmployeePermissions;
import vn.crewlink.employee.internal.access.EmployeeAccess;
import vn.crewlink.employee.internal.profile.EmployeeRepository;
import vn.crewlink.platform.BusinessConflictException;

@Service
class EmergencyContactService {
	private final EmergencyContactRepository contacts;
	private final EmployeeRepository employees;
	private final EmployeeAccess access;
	private final EmergencyContactMapper mapper;

	EmergencyContactService(EmergencyContactRepository contacts, EmployeeRepository employees,
			EmployeeAccess access, EmergencyContactMapper mapper) {
		this.contacts = contacts; this.employees = employees; this.access = access; this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	List<EmergencyContactResponse> list(UUID employeeId) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_READ, employeeId);
		return contacts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).stream()
				.map(mapper::toResponse).toList();
	}

	@Transactional(readOnly = true)
	EmergencyContactResponse get(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_READ, employeeId);
		return mapper.toResponse(find(employeeId, id));
	}

	@Transactional
	EmergencyContactResponse create(UUID employeeId, EmergencyContactRequest request) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_WRITE, employeeId);
		boolean first = contacts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).isEmpty();
		boolean primary = first || Boolean.TRUE.equals(request.primary());
		if (primary && !first) demoteCurrent(employeeId);
		return mapper.toResponse(contacts.save(new EmergencyContact(employeeId, request, primary)));
	}

	@Transactional
	EmergencyContactResponse update(UUID employeeId, UUID id, EmergencyContactRequest request) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_WRITE, employeeId);
		EmergencyContact contact = find(employeeId, id);
		contact.update(request);
		return mapper.toResponse(contact);
	}

	@Transactional
	EmergencyContactResponse makePrimary(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_WRITE, employeeId);
		EmergencyContact contact = find(employeeId, id);
		if (!contact.isPrimary()) {
			demoteCurrent(employeeId);
			contact.setPrimary(true);
		}
		return mapper.toResponse(contact);
	}

	@Transactional
	void archive(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_WRITE, employeeId);
		EmergencyContact contact = find(employeeId, id);
		if (contact.isPrimary() && contacts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).size() > 1) {
			throw new BusinessConflictException("Chọn liên hệ khẩn cấp chính khác trước khi hủy");
		}
		contact.archive();
	}

	private void demoteCurrent(UUID employeeId) {
		contacts.findByEmployeeIdAndPrimaryTrueAndArchivedAtIsNull(employeeId).ifPresent(current -> {
			current.setPrimary(false);
			// Index duy nhất phải thấy bản ghi cũ đã hạ trước khi đặt liên hệ mới làm chính.
			contacts.saveAndFlush(current);
		});
	}

	private void requireEmployee(String permission, UUID employeeId) {
		access.requireEmployee(permission, employeeId);
		if (!employees.existsById(employeeId)) throw new NoSuchElementException("Không tìm thấy nhân viên: " + employeeId);
	}

	private EmergencyContact find(UUID employeeId, UUID id) {
		return contacts.findByIdAndEmployeeIdAndArchivedAtIsNull(id, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy liên hệ khẩn cấp: " + id));
	}
}
