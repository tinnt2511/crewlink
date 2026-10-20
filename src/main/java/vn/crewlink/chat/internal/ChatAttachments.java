package vn.crewlink.chat.internal;

import java.util.Locale;
import java.util.Map;

/**
 * Quy tắc nhận tệp chat. Danh sách trắng theo đuôi tệp và content type do server tự gán từ đuôi (không tin
 * Content-Type client gửi) — loại trừ HTML/SVG/JS vì tệp được phục vụ inline từ origin của backend.
 */
final class ChatAttachments {

	static final long MAX_BYTES = 10L * 1024 * 1024;
	static final int MAX_NAME_LENGTH = 255;

	private static final Map<String, String> IMAGE_TYPES = Map.of(
			"jpg", "image/jpeg",
			"jpeg", "image/jpeg",
			"png", "image/png",
			"gif", "image/gif",
			"webp", "image/webp");

	private static final Map<String, String> FILE_TYPES = Map.ofEntries(
			Map.entry("pdf", "application/pdf"),
			Map.entry("doc", "application/msword"),
			Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
			Map.entry("xls", "application/vnd.ms-excel"),
			Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
			Map.entry("ppt", "application/vnd.ms-powerpoint"),
			Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
			Map.entry("txt", "text/plain"),
			Map.entry("csv", "text/csv"),
			Map.entry("zip", "application/zip"));

	record Accepted(String displayName, String contentType, MessageType type) {}

	private ChatAttachments() {
	}

	static Accepted accept(String originalName, byte[] bytes) {
		String name = displayName(originalName);
		String extension = extension(name);
		String imageType = IMAGE_TYPES.get(extension);
		if (imageType != null) {
			// Đuôi ảnh mà nội dung không phải ảnh thì từ chối, kẻo client hiển thị như ảnh một tệp tuỳ ý.
			if (!looksLikeImage(bytes)) {
				throw new IllegalArgumentException("Tệp không phải ảnh hợp lệ");
			}
			return new Accepted(name, imageType, MessageType.IMAGE);
		}
		String fileType = FILE_TYPES.get(extension);
		if (fileType == null) {
			throw new IllegalArgumentException("Không hỗ trợ loại tệp này. Cho phép: ảnh (jpg, png, gif, webp), "
					+ "pdf, doc, docx, xls, xlsx, ppt, pptx, txt, csv, zip");
		}
		return new Accepted(name, fileType, MessageType.FILE);
	}

	/** Bỏ đường dẫn và ký tự điều khiển, giữ tiếng Việt; tên quá dài thì cắt phần thân, giữ đuôi. */
	static String displayName(String raw) {
		if (raw == null) {
			throw new IllegalArgumentException("Thiếu tên tệp");
		}
		String name = raw.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty() || name.equals(".") || name.equals("..")) {
			throw new IllegalArgumentException("Thiếu tên tệp");
		}
		if (name.length() > MAX_NAME_LENGTH) {
			String extension = extension(name);
			int keep = MAX_NAME_LENGTH - (extension.isEmpty() ? 0 : extension.length() + 1);
			name = name.substring(0, keep) + (extension.isEmpty() ? "" : "." + extension);
		}
		return name;
	}

	private static String extension(String name) {
		int dot = name.lastIndexOf('.');
		return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	private static boolean looksLikeImage(byte[] b) {
		return startsWith(b, 0xFF, 0xD8, 0xFF)
				|| startsWith(b, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)
				|| startsWith(b, 'G', 'I', 'F', '8')
				|| (startsWith(b, 'R', 'I', 'F', 'F') && b.length >= 12 && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P');
	}

	private static boolean startsWith(byte[] b, int... prefix) {
		if (b.length < prefix.length) {
			return false;
		}
		for (int i = 0; i < prefix.length; i++) {
			if ((b[i] & 0xFF) != prefix[i]) {
				return false;
			}
		}
		return true;
	}
}
