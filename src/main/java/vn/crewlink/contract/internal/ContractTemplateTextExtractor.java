package vn.crewlink.contract.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;

final class ContractTemplateTextExtractor {
	private static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
	private static final int MAX_TEXT_LENGTH = 100_000;

	String extract(String filename, byte[] bytes) {
		if (filename == null || bytes == null || bytes.length == 0) {
			throw new IllegalArgumentException("Vui lòng chọn tệp DOCX hoặc PDF không rỗng.");
		}
		if (bytes.length > MAX_FILE_BYTES) {
			throw new IllegalArgumentException("Tệp mẫu không được vượt quá 10 MB.");
		}

		String lowerName = filename.toLowerCase(Locale.ROOT);
		String text;
		try {
			if (lowerName.endsWith(".docx")) {
				if (!hasZipSignature(bytes)) throw unsupportedFile();
				text = extractDocx(bytes);
			} else if (lowerName.endsWith(".pdf")) {
				if (!hasPdfHeader(bytes)) throw unsupportedFile();
				text = extractPdf(bytes);
			} else {
				throw unsupportedFile();
			}
		} catch (IOException ex) {
			throw new IllegalArgumentException("Không đọc được tệp mẫu. Vui lòng kiểm tra định dạng và thử lại.", ex);
		}

		String normalized = text.replace('\r', '\n').replace('\f', '\n').replaceAll("[\\t ]+\\n", "\n").trim();
		if (normalized.isBlank()) {
			throw new IllegalArgumentException("Không tìm thấy văn bản trong tệp. PDF scan cần được nhận dạng OCR trước khi tải lên.");
		}
		if (normalized.length() > MAX_TEXT_LENGTH) {
			throw new IllegalArgumentException("Nội dung sau khi trích xuất vượt quá 100.000 ký tự.");
		}
		return normalized;
	}

	private static String extractDocx(byte[] bytes) throws IOException {
		StringBuilder text = new StringBuilder();
		try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
			document.getBodyElements().forEach(element -> {
				if (element instanceof XWPFParagraph paragraph) {
					appendLine(text, paragraph.getText());
				} else if (element instanceof XWPFTable table) {
					for (var row : table.getRows()) {
						appendLine(text, String.join("\t", row.getTableCells().stream()
								.map(cell -> cell.getText().replace('\n', ' ')).toList()));
					}
				}
			});
			document.getHeaderList().forEach(header -> header.getParagraphs().forEach(p -> appendLine(text, p.getText())));
			document.getFooterList().forEach(footer -> footer.getParagraphs().forEach(p -> appendLine(text, p.getText())));
		}
		return text.toString();
	}

	private static String extractPdf(byte[] bytes) throws IOException {
		try (var document = Loader.loadPDF(bytes)) {
			var stripper = new PDFTextStripper() {
				private int extractedLength;
				@Override
				protected void writeString(String text, java.util.List<TextPosition> positions) throws IOException {
					extractedLength += text.length();
					if (extractedLength > MAX_TEXT_LENGTH) {
						throw new IllegalArgumentException("Nội dung sau khi trích xuất vượt quá 100.000 ký tự.");
					}
					super.writeString(text, positions);
				}
			};
			StringWriter output = new StringWriter();
			stripper.writeText(document, output);
			return output.toString();
		}
	}

	private static void appendLine(StringBuilder text, String line) {
		if (!line.isBlank()) {
			if (text.length() + line.length() > MAX_TEXT_LENGTH) {
				throw new IllegalArgumentException("Nội dung sau khi trích xuất vượt quá 100.000 ký tự.");
			}
			text.append(line).append('\n');
		}
	}

	private static boolean hasZipSignature(byte[] bytes) {
		return bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K'
				&& (bytes[2] == 3 && bytes[3] == 4 || bytes[2] == 5 && bytes[3] == 6 || bytes[2] == 7 && bytes[3] == 8);
	}

	private static boolean hasPdfHeader(byte[] bytes) {
		String prefix = new String(bytes, 0, Math.min(bytes.length, 1024), StandardCharsets.US_ASCII);
		return prefix.contains("%PDF-");
	}

	private static IllegalArgumentException unsupportedFile() {
		return new IllegalArgumentException("Chỉ hỗ trợ tệp DOCX hoặc PDF đúng định dạng.");
	}
}
