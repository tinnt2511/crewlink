package vn.crewlink.platform;

/**
 * Ném ra khi một module thiếu các module phụ thuộc bắt buộc để hoạt động.
 */
public class ModuleDependencyException extends IllegalStateException {

	private final String sourceModule;
	private final String missingModule;

	public ModuleDependencyException(String sourceModule, String missingModule) {
		super(formatMessage(sourceModule, missingModule));
		this.sourceModule = sourceModule;
		this.missingModule = missingModule;
	}

	public String getSourceModule() {
		return sourceModule;
	}

	public String getMissingModule() {
		return missingModule;
	}

	private static String formatMessage(String sourceModule, String missingModule) {
		return String.format(
				"""
				
				========================================================================================
				[CREWLINK MODULE DEPENDENCY ERROR]
				Khởi động thất bại: Module [%s] yêu cầu bắt buộc phải có Module [%s].
				Module [%s] hiện không được cài đặt, không tìm thấy hoặc bị vô hiệu hóa!
				Vui lòng kích hoạt/cài đặt Module [%s] trước khi sử dụng Module [%s].
				========================================================================================
				""",
				sourceModule, missingModule, missingModule, missingModule, sourceModule);
	}
}
