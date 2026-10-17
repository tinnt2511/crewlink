package vn.crewlink.iam.internal.directory;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.iam.UserDirectory;

/** Đổi nhân viên sang tài khoản đăng nhập để giao diện chọn người theo mã nhân viên thay vì nhập UUID tài khoản. */
@RestController
@RequestMapping("/api/iam/directory")
class UserDirectoryController {
	private final UserDirectory directory;
	UserDirectoryController(UserDirectory directory) { this.directory = directory; }
	record UsersOfEmployeesRequest(@NotEmpty @Size(max = 100) List<UUID> employeeIds) {}
	record EmployeesOfUsersRequest(@NotEmpty @Size(max = 100) List<UUID> userIds) {}
	/** Trả {employeeId: userId} chỉ cho nhân viên có tài khoản ACTIVE; nhân viên không có tài khoản vắng mặt. */
	@PostMapping("/users-of-employees")
	@PreAuthorize("isAuthenticated()")
	Map<UUID, UUID> usersOfEmployees(@Valid @RequestBody UsersOfEmployeesRequest request) {
		return directory.usersOfEmployees(request.employeeIds());
	}
	/** Trả {userId: employeeId} để giao diện hiển thị người duyệt/người ký theo nhân viên thay vì UUID tài khoản. */
	@PostMapping("/employees-of-users")
	@PreAuthorize("isAuthenticated()")
	Map<UUID, UUID> employeesOfUsers(@Valid @RequestBody EmployeesOfUsersRequest request) {
		return directory.employeesOfUsers(request.userIds());
	}
}
