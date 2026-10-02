package vn.crewlink.contract.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

@Component
class ContractRenderer {
	private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([a-zA-Z][a-zA-Z0-9]*)}");
	byte[] render(String body, Map<String, String> values) {
		Matcher matcher = PLACEHOLDER.matcher(body);
		StringBuilder content = new StringBuilder();
		while (matcher.find()) {
			String value = values.get(matcher.group(1));
			if (value == null) throw new IllegalArgumentException("Biến mẫu không hỗ trợ: " + matcher.group(1));
			matcher.appendReplacement(content, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(content);
		if (content.indexOf("${") >= 0) throw new IllegalArgumentException("Biến mẫu chưa được thay thế");
		try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			for (String line : content.toString().split("\\R", -1)) {
				var paragraph = document.createParagraph();
				paragraph.createRun().setText(line.isEmpty() ? " " : line);
			}
			document.write(output);
			return output.toByteArray();
		} catch (IOException ex) { throw new IllegalStateException("Không thể tạo DOCX", ex); }
	}
}
