package vn.crewlink.platform;

/**
 * Mã permission do platform sở hữu.
 *
 * <p>Platform không được phụ thuộc iam ({@code allowedDependencies = {}}) nên
 * không tự triển khai {@code PermissionPatch}; iam khai báo patch tương ứng
 * (module owner = {@code platform}) và tham chiếu các hằng số ở đây, giữ đúng
 * chiều phụ thuộc iam → platform.
 */
public final class PlatformPermissions {

	/** Xem nhật ký truy vết request API. */
	public static final String API_TRACE_READ = "API_TRACE_READ";

	/** Xem danh mục job định kỳ, lịch chạy và lịch sử chạy. */
	public static final String JOB_READ = "JOB_READ";

	private PlatformPermissions() {}
}
