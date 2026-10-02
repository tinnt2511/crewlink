package vn.crewlink.employee;

import java.time.LocalDate;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Hợp đồng dữ liệu tối thiểu cho Social; không chứa định danh pháp lý, địa chỉ hay dữ liệu nhân sự nội bộ. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SocialEmployeeProfile(UUID id, String fullName, String avatarUrl,
		String phone, String email, LocalDate birthDate) {}
