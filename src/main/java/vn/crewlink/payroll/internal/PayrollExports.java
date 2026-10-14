package vn.crewlink.payroll.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Ghi XLSX/CSV cho báo cáo lương; gom một chỗ để chặn công thức Excel và giữ số tài khoản dạng chữ. */
final class PayrollExports {
	static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
	private PayrollExports() {}

	/** Ô có thể là số (BigDecimal/Integer) hoặc chữ; chữ bắt đầu bằng = + - @ bị đệm dấu nháy để Excel không chạy như công thức. */
	static byte[] xlsx(String sheetName, List<String> headers, List<List<Object>> rows) {
		try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
			Sheet sheet = wb.createSheet(sheetName);
			CellStyle bold = wb.createCellStyle();
			Font font = wb.createFont(); font.setBold(true); bold.setFont(font);
			Row head = sheet.createRow(0);
			for (int c = 0; c < headers.size(); c++) { Cell cell = head.createCell(c); cell.setCellValue(headers.get(c)); cell.setCellStyle(bold); }
			int r = 1;
			for (List<Object> values : rows) {
				Row row = sheet.createRow(r++);
				for (int c = 0; c < values.size(); c++) {
					Object v = values.get(c);
					Cell cell = row.createCell(c);
					if (v instanceof BigDecimal d) cell.setCellValue(d.doubleValue());
					else if (v instanceof Number n) cell.setCellValue(n.doubleValue());
					else cell.setCellValue(safe(v == null ? "" : v.toString()));
				}
			}
			for (int c = 0; c < headers.size(); c++) sheet.autoSizeColumn(c);
			wb.write(out);
			return out.toByteArray();
		} catch (IOException ex) { throw new IllegalStateException("Không tạo được file XLSX", ex); }
	}

	/** CSV UTF-8 có BOM để Excel mở đúng tiếng Việt; mọi ô đều được đặt trong dấu nháy kép. */
	static byte[] csv(List<String> headers, List<List<Object>> rows) {
		StringBuilder sb = new StringBuilder("﻿");
		sb.append(String.join(",", headers.stream().map(PayrollExports::quote).toList())).append("\r\n");
		for (List<Object> values : rows)
			sb.append(String.join(",", values.stream().map(v -> quote(v instanceof BigDecimal d ? d.toPlainString() : v == null ? "" : safe(v.toString()))).toList())).append("\r\n");
		return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
	}

	static ResponseEntity<byte[]> download(byte[] body, String filename, boolean csv) {
		return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
				.contentType(MediaType.parseMediaType(csv ? "text/csv;charset=UTF-8" : XLSX)).body(body);
	}

	/** Nội dung chuyển khoản ngân hàng thường không nhận dấu tiếng Việt. */
	static String ascii(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D');
	}

	private static String safe(String s) { return !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? "'" + s : s; }
	private static String quote(Object s) { return "\"" + s.toString().replace("\"", "\"\"") + "\""; }
}
