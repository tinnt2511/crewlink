package vn.crewlink.contract.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

class ContractTemplateTextExtractorTest {
	private final ContractTemplateTextExtractor extractor = new ContractTemplateTextExtractor();

	@Test
	void extractsDocxParagraphsAndTables() throws Exception {
		byte[] bytes;
		try (var document = new XWPFDocument(); var output = new ByteArrayOutputStream()) {
			document.createParagraph().createRun().setText("Employment agreement ${employeeName}");
			var row = document.createTable(1, 2).getRow(0);
			row.getCell(0).setText("Employee");
			row.getCell(1).setText("${employeeCode}");
			document.write(output);
			bytes = output.toByteArray();
		}

		assertThat(extractor.extract("agreement.docx", bytes))
				.contains("Employment agreement ${employeeName}", "Employee\t${employeeCode}");
	}

	@Test
	void extractsPdfText() throws Exception {
		byte[] bytes;
		try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
			var page = new PDPage();
			document.addPage(page);
			try (var content = new PDPageContentStream(document, page)) {
				content.beginText();
				content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
				content.newLineAtOffset(50, 700);
				content.showText("Employment agreement ${employeeName}");
				content.endText();
			}
			document.save(output);
			bytes = output.toByteArray();
		}

		assertThat(extractor.extract("agreement.pdf", bytes)).contains("Employment agreement ${employeeName}");
	}

	@Test
	void rejectsUnsupportedOrUnparseableFiles() {
		assertThatThrownBy(() -> extractor.extract("agreement.doc", new byte[] { 'P', 'K', 3, 4 }))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Chỉ hỗ trợ");
		assertThatThrownBy(() -> extractor.extract("agreement.pdf", "not a PDF".getBytes()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("đúng định dạng");
	}
}
