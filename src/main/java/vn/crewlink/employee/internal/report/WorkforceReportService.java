package vn.crewlink.employee.internal.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.organization.OrganizationQuery;

/**
 * Báo cáo nhân sự (XS-03): biến động, nghỉ việc và cơ cấu. Chỉ đọc từ hồ sơ và điều động đã có,
 * tính theo ngày hiệu lực nên số liệu quá khứ không đổi khi nhân viên được điều chuyển sau đó.
 */
@Service
@Transactional(readOnly = true)
class WorkforceReportService {
	record MonthRow(String month, int hires, int terminations, int headcountEnd) {}
	record CountRow(String key, String label, int headcount) {}
	record Report(LocalDate from, LocalDate to, int headcountStart, int headcountEnd, int hires, int terminations,
			BigDecimal turnoverPercent, List<MonthRow> months, List<CountRow> byOrgUnit, List<CountRow> byJobLevel,
			List<CountRow> bySeniority) {}

	/** Ngày vào làm: hồ sơ chưa nhập thì lấy ngày tạo để không bị loại khỏi quân số. */
	private static final String HIRED = "COALESCE(e.hired_at, e.created_at::date)";
	private final JdbcTemplate jdbc;
	private final OrganizationQuery organizations;
	WorkforceReportService(JdbcTemplate jdbc, OrganizationQuery organizations) { this.jdbc = jdbc; this.organizations = organizations; }

	Report report(UUID tenantId, LocalDate from, LocalDate to) {
		if (to.isBefore(from)) throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
		if (java.time.temporal.ChronoUnit.MONTHS.between(from, to) > 36) throw new IllegalArgumentException("Khoảng báo cáo tối đa 36 tháng");
		int start = headcount(tenantId, from.minusDays(1));
		int end = headcount(tenantId, to);
		int hires = count(tenantId, HIRED, from, to), terminations = count(tenantId, "e.terminated_at", from, to);
		// Tỷ lệ nghỉ việc theo quân số bình quân đầu/cuối kỳ; quân số 0 thì không có tỷ lệ.
		BigDecimal avg = BigDecimal.valueOf(start + end).divide(BigDecimal.valueOf(2));
		BigDecimal turnover = avg.signum() == 0 ? BigDecimal.ZERO
				: BigDecimal.valueOf(terminations).multiply(BigDecimal.valueOf(100)).divide(avg, 2, RoundingMode.HALF_UP);
		return new Report(from, to, start, end, hires, terminations, turnover, months(tenantId, from, to),
				byOrgUnit(tenantId, to), byJobLevel(tenantId, to), bySeniority(tenantId, to));
	}

	/** Đang làm tại ngày `date`: đã vào làm và chưa nghỉ (ngày nghỉ là ngày đầu tiên không còn làm). */
	private int headcount(UUID tenantId, LocalDate date) {
		return jdbc.queryForObject("SELECT count(*) FROM employees e WHERE e.tenant_id = ? AND " + HIRED + " <= ? "
				+ "AND (e.terminated_at IS NULL OR e.terminated_at > ?)", Integer.class, tenantId, date, date);
	}
	private int count(UUID tenantId, String column, LocalDate from, LocalDate to) {
		return jdbc.queryForObject("SELECT count(*) FROM employees e WHERE e.tenant_id = ? AND " + column + " BETWEEN ? AND ?",
				Integer.class, tenantId, from, to);
	}

	private List<MonthRow> months(UUID tenantId, LocalDate from, LocalDate to) {
		List<MonthRow> rows = new ArrayList<>();
		for (YearMonth ym = YearMonth.from(from); !ym.isAfter(YearMonth.from(to)); ym = ym.plusMonths(1)) {
			LocalDate a = ym.atDay(1).isBefore(from) ? from : ym.atDay(1), b = ym.atEndOfMonth().isAfter(to) ? to : ym.atEndOfMonth();
			rows.add(new MonthRow(ym.toString(), count(tenantId, HIRED, a, b), count(tenantId, "e.terminated_at", a, b), headcount(tenantId, b)));
		}
		return rows;
	}

	private List<CountRow> byOrgUnit(UUID tenantId, LocalDate at) {
		return jdbc.query("SELECT a.org_unit_id, count(*) FROM employees e JOIN employee_assignments a ON a.employee_id = e.id "
				+ "AND a.status = 'ACTIVE' AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?) WHERE e.tenant_id = ? AND " + HIRED
				+ " <= ? AND (e.terminated_at IS NULL OR e.terminated_at > ?) GROUP BY a.org_unit_id", (rs, n) -> {
			UUID unit = rs.getObject(1, UUID.class);
			String name = organizations.unitNameAt(unit, at);
			return new CountRow(unit.toString(), name == null ? unit.toString() : name, rs.getInt(2));
		}, at, at, tenantId, at, at).stream().sorted(java.util.Comparator.comparing(CountRow::label)).toList();
	}

	private List<CountRow> byJobLevel(UUID tenantId, LocalDate at) {
		return jdbc.query("SELECT jl.code, jl.name, count(*) FROM employees e JOIN employee_assignments a ON a.employee_id = e.id "
				+ "AND a.status = 'ACTIVE' AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?) JOIN positions p ON p.id = a.position_id "
				+ "JOIN job_levels jl ON jl.id = p.job_level_id WHERE e.tenant_id = ? AND " + HIRED
				+ " <= ? AND (e.terminated_at IS NULL OR e.terminated_at > ?) GROUP BY jl.code, jl.name, jl.rank ORDER BY jl.rank",
				(rs, n) -> new CountRow(rs.getString(1), rs.getString(2), rs.getInt(3)), at, at, tenantId, at, at);
	}

	/** Thâm niên tính từ ngày vào làm đến ngày báo cáo, chia bốn khoảng cố định để so sánh giữa các kỳ. */
	private List<CountRow> bySeniority(UUID tenantId, LocalDate at) {
		int[] buckets = new int[4];
		jdbc.query("SELECT " + HIRED + " FROM employees e WHERE e.tenant_id = ? AND " + HIRED
				+ " <= ? AND (e.terminated_at IS NULL OR e.terminated_at > ?)", rs -> {
			long years = java.time.temporal.ChronoUnit.YEARS.between(rs.getObject(1, LocalDate.class), at);
			buckets[years < 1 ? 0 : years < 3 ? 1 : years < 5 ? 2 : 3]++;
		}, tenantId, at, at);
		return List.of(new CountRow("lt1", "Dưới 1 năm", buckets[0]), new CountRow("1to3", "1 đến dưới 3 năm", buckets[1]),
				new CountRow("3to5", "3 đến dưới 5 năm", buckets[2]), new CountRow("gte5", "Từ 5 năm", buckets[3]));
	}
}
