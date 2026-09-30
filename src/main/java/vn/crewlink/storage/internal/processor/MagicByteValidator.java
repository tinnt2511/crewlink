package vn.crewlink.storage.internal.processor;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import org.springframework.stereotype.Component;

/**
 * Kiểm tra mã byte đầu tệp (Magic Bytes) để xác thực định dạng file thực tế,
 * ngăn chặn tấn công giả mạo đuôi tệp tin (File Upload Spoofing / Malicious Executables).
 */
@Component
public class MagicByteValidator {

	private static final byte[] JPEG_MAGIC = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
	private static final byte[] PNG_MAGIC = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
	private static final byte[] GIF_MAGIC = "GIF8".getBytes();
	private static final byte[] PDF_MAGIC = "%PDF".getBytes();

	/**
	 * Đọc tối đa 16 bytes đầu để nhận diện MIME Type thực tế.
	 */
	public String detectContentType(InputStream inputStream, String declaredContentType, String filename) {
		if (!inputStream.markSupported()) {
			inputStream = new BufferedInputStream(inputStream);
		}

		try {
			inputStream.mark(32);
			byte[] header = new byte[32];
			int read = inputStream.read(header);
			inputStream.reset();

			if (read < 4) {
				return declaredContentType != null ? declaredContentType : "application/octet-stream";
			}

			if (startsWith(header, JPEG_MAGIC)) {
				return "image/jpeg";
			}
			if (startsWith(header, PNG_MAGIC)) {
				return "image/png";
			}
			if (startsWith(header, GIF_MAGIC)) {
				return "image/gif";
			}
			if (startsWith(header, PDF_MAGIC)) {
				return "application/pdf";
			}
			// WebP (RIFF....WEBP)
			if (header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
					&& header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
				return "image/webp";
			}
			// MP4 / MOV (....ftyp)
			if (read >= 8 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p') {
				return "video/mp4";
			}

			return declaredContentType != null ? declaredContentType : "application/octet-stream";
		}
		catch (IOException e) {
			return declaredContentType != null ? declaredContentType : "application/octet-stream";
		}
	}

	private boolean startsWith(byte[] data, byte[] prefix) {
		if (data.length < prefix.length) return false;
		for (int i = 0; i < prefix.length; i++) {
			if (data[i] != prefix[i]) return false;
		}
		return true;
	}
}
