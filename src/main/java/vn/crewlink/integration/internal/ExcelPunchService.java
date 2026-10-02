package vn.crewlink.integration.internal;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import vn.crewlink.attendance.AttendanceIngest;
import vn.crewlink.attendance.AttendanceReportQuery;

@Service
class ExcelPunchService {
	private static final String[] COLUMNS = {"employeeId", "workSiteId", "source", "direction", "externalEventId", "occurredAt"};
	private final AttendanceIngest attendance;
	private final AttendanceReportQuery reports;
	ExcelPunchService(AttendanceIngest attendance, AttendanceReportQuery reports) {
		this.attendance = attendance; this.reports = reports;
	}
	@Transactional
	List<UUID> importPunches(UUID tenantId, MultipartFile file) {
		if (file.isEmpty() || file.getSize() > 5_000_000) throw new IllegalArgumentException("Excel phải có dung lượng 1–5 MB");
		try (InputStream input = file.getInputStream(); XSSFWorkbook workbook = new XSSFWorkbook(input)) {
			if (workbook.getNumberOfSheets() != 1 || workbook.getSheetAt(0).getPhysicalNumberOfRows() > 1001)
				throw new IllegalArgumentException("Excel tối đa 1000 sự kiện trong một sheet");
			var sheet = workbook.getSheetAt(0);
			Row header = sheet.getRow(0);
			for (int c = 0; c < COLUMNS.length; c++)
				if (header == null || !COLUMNS[c].equals(text(header, c)))
					throw new IllegalArgumentException("Header Excel không hợp lệ tại cột " + (c + 1));
			List<AttendanceIngest.ExternalPunch> parsed = new ArrayList<>();
			for (int r = 1; r <= sheet.getLastRowNum(); r++) {
				Row row = sheet.getRow(r);
				if (row == null) continue;
				try {
					parsed.add(new AttendanceIngest.ExternalPunch(tenantId, UUID.fromString(text(row, 0)),
							UUID.fromString(text(row, 1)), text(row, 2), text(row, 3), text(row, 4),
							Instant.parse(text(row, 5)), null, null));
				} catch (RuntimeException ex) {
					throw new IllegalArgumentException("Dòng Excel " + (r + 1) + " không hợp lệ", ex);
				}
			}
			List<UUID> ids = new ArrayList<>();
			for (var punch : parsed) ids.add(attendance.ingest(punch));
			return ids;
		} catch (java.io.IOException ex) {
			throw new IllegalArgumentException("Không đọc được file XLSX", ex);
		}
	}
	byte[] exportPunches(UUID tenantId, Instant from, Instant to) {
		if (!from.isBefore(to) || to.isAfter(from.plusSeconds(366L * 86400)))
			throw new IllegalArgumentException("Khoảng xuất tối đa 366 ngày");
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("attendance");
			Row header = sheet.createRow(0);
			for (int c = 0; c < COLUMNS.length; c++) header.createCell(c).setCellValue(COLUMNS[c]);
			int index = 1;
			for (var p : reports.punches(tenantId, from, to)) {
				Row row = sheet.createRow(index++);
				String[] values = {p.employeeId().toString(), p.workSiteId().toString(), p.source(), p.direction(),
						p.externalEventId(), p.occurredAt().toString()};
				for (int c = 0; c < values.length; c++) row.createCell(c).setCellValue(values[c]);
			}
			workbook.write(bytes);
			return bytes.toByteArray();
		} catch (java.io.IOException ex) {
			throw new IllegalStateException("Không tạo được file XLSX", ex);
		}
	}
	private String text(Row row, int index) {
		Cell cell = row.getCell(index);
		if (cell == null || cell.getCellType() != CellType.STRING)
			throw new IllegalArgumentException("Chỉ chấp nhận ô văn bản, không chạy công thức Excel");
		return cell.getStringCellValue().trim();
	}
}
