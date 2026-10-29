package vn.crewlink.storage.internal.service;

/** Dựng URL tải tệp. Chữ ký chỉ phủ fileId + expires nên host không ảnh hưởng tới việc verify. */
final class StorageUrls {

	static final String FILES_PATH = "/api/storage/files";

	private StorageUrls() {}

	/** Rỗng → đường dẫn tương đối; có giá trị → ghép trước path (bỏ dấu '/' cuối). */
	static String filesBase(String publicBaseUrl) {
		if (publicBaseUrl == null || publicBaseUrl.isBlank()) return FILES_PATH;
		String trimmed = publicBaseUrl.strip();
		while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
		return trimmed + FILES_PATH;
	}

	static String signed(String filesBase, Object fileId, long expiresAt, String signature) {
		return String.format("%s/signed/%s?expires=%d&signature=%s", filesBase, fileId, expiresAt, signature);
	}
}
