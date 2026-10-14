package vn.crewlink.organization;

/**
 * Chế độ triển khai công ty, cấu hình qua {@code crewlink.organization.company-mode}
 * (biến môi trường {@code CREWLINK_COMPANY_MODE}).
 */
public enum CompanyMode {
	/** Chỉ một công ty: luôn dùng công ty đầu tiên làm mặc định. */
	SINGLE,

	/** Nhiều công ty (tenants): ưu tiên công ty của nhân viên đăng nhập, không có thì công ty đầu tiên. */
	MULTIPLE
}
