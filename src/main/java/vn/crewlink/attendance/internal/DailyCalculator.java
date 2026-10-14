package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Engine công ngày (TS-01, TS-03): hàm thuần từ (ca, log, đơn đã duyệt) ra công ngày, không đọc DB và
 * không có trạng thái, nên cùng đầu vào luôn cho cùng kết quả (nguyên tắc "công ngày là dữ liệu dẫn xuất").
 * Mọi ngưỡng là hằng số có tên để dễ đưa ra cấu hình tenant khi khách hàng yêu cầu.
 */
final class DailyCalculator {
	/** Tăng khi đổi luật tính để biết bản ghi công ngày nào cần tính lại. */
	static final int VERSION = 1;
	static final double FULL_DAY_RATIO = 0.9;
	static final double HALF_DAY_RATIO = 0.5;
	/** Làm thêm không có đơn từ mức này mới báo bất thường, tránh báo nhiễu vì ra trễ vài phút. */
	static final int UNAPPROVED_OT_ALERT_MINUTES = 30;
	private static final int WINDOW_BEFORE_HOURS = 4;
	private static final int WINDOW_AFTER_HOURS = 6;
	private static final LocalTime NIGHT_START = LocalTime.of(22, 0);
	private static final LocalTime NIGHT_END = LocalTime.of(6, 0);

	record Shift(LocalTime start, LocalTime end, int breakMinutes, int toleranceMinutes) {}
	record Punch(Instant at, boolean in) {}
	enum DayType { WORKDAY, REST, HOLIDAY }
	/** @param leaveKind loại nghỉ đã duyệt (ANNUAL, UNPAID, STATUTORY, BUSINESS_TRIP) hoặc null. */
	record Input(LocalDate date, ZoneId zone, DayType dayType, Shift shift, List<Punch> punches,
			String leaveKind, int approvedOtMinutes, int excusedLateMinutes, int excusedEarlyMinutes,
			boolean explanationApproved, Instant now) {}
	record Result(String status, String workCode, Instant firstIn, Instant lastOut, int workedMinutes,
			int lateMinutes, int earlyMinutes, int nightMinutes, int otWeekdayMinutes, int otRestMinutes,
			int otHolidayMinutes, BigDecimal paidUnits, List<String> anomalies) {}

	private DailyCalculator() {}

	static Instant shiftStart(LocalDate date, Shift shift, ZoneId zone) {
		return date.atTime(shift.start()).atZone(zone).toInstant();
	}
	/** Ca có giờ kết thúc không sau giờ bắt đầu là ca qua đêm; công tính về ngày bắt đầu ca. */
	static Instant shiftEnd(LocalDate date, Shift shift, ZoneId zone) {
		LocalDate endDate = shift.end().isAfter(shift.start()) ? date : date.plusDays(1);
		return endDate.atTime(shift.end()).atZone(zone).toInstant();
	}

	/**
	 * Khoảng thời gian log được gán cho ngày công {@code date}. Các ngày kề nhau chia nhau ranh giới tại
	 * điểm giữa hai ca nên một log chỉ thuộc đúng một ngày; ngày không có ca lấy phần còn lại trong ngày
	 * dương lịch (để vẫn nhận log làm ngày nghỉ) nhưng không lấn vào cửa sổ của ca kề.
	 */
	static Instant[] window(LocalDate date, ZoneId zone, Shift shift, Shift previous, Shift next) {
		Instant start, end;
		Instant previousEnd = previous == null ? null : shiftEnd(date.minusDays(1), previous, zone);
		Instant nextStart = next == null ? null : shiftStart(date.plusDays(1), next, zone);
		if (shift != null) {
			Instant s = shiftStart(date, shift, zone), e = shiftEnd(date, shift, zone);
			start = s.minus(Duration.ofHours(WINDOW_BEFORE_HOURS));
			end = e.plus(Duration.ofHours(WINDOW_AFTER_HOURS));
			if (previousEnd != null) start = max(start, midpoint(previousEnd, s));
			if (nextStart != null) end = min(end, midpoint(e, nextStart));
		} else {
			start = date.atStartOfDay(zone).toInstant();
			end = date.plusDays(1).atStartOfDay(zone).toInstant();
			if (previousEnd != null) start = max(start, previousEnd.plus(Duration.ofHours(WINDOW_AFTER_HOURS)));
			if (nextStart != null) end = min(end, nextStart.minus(Duration.ofHours(WINDOW_BEFORE_HOURS)));
		}
		return new Instant[] { start, end };
	}

	static Result compute(Input in) {
		List<String> anomalies = new ArrayList<>();
		List<Instant> ins = in.punches().stream().filter(Punch::in).map(Punch::at).sorted().toList();
		List<Instant> outs = in.punches().stream().filter(p -> !p.in()).map(Punch::at).sorted().toList();
		Instant firstIn = ins.isEmpty() ? null : ins.getFirst();
		Instant lastOut = outs.isEmpty() ? null : outs.getLast();
		// Log ra không đứng sau log vào đầu tiên là dữ liệu đảo thứ tự, coi như thiếu log ra.
		if (firstIn != null && lastOut != null && !lastOut.isAfter(firstIn)) lastOut = null;
		boolean complete = firstIn != null && lastOut != null;

		if (in.leaveKind() != null) return leaveDay(in, firstIn, lastOut, anomalies);
		if (in.dayType() != DayType.WORKDAY || in.shift() == null) return nonWorkingDay(in, firstIn, lastOut, complete, anomalies);

		Shift shift = in.shift();
		Instant s = shiftStart(in.date(), shift, in.zone()), e = shiftEnd(in.date(), shift, in.zone());
		int net = Math.max(1, minutes(s, e) - shift.breakMinutes());
		// Chưa hết cửa sổ ca thì chưa kết luận thiếu log; tránh báo bất thường cho ca đang diễn ra.
		boolean pending = in.now() != null && in.now().isBefore(e.plus(Duration.ofHours(2)));
		if (!complete) {
			if (pending) return result("PENDING", "", firstIn, lastOut, 0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO, anomalies);
			if (in.explanationApproved()) return result("PRESENT", "X", firstIn, lastOut, net, 0, 0, 0, 0, 0, 0, BigDecimal.ONE, anomalies);
			if (firstIn == null && lastOut == null) {
				anomalies.add("ABSENT_NO_LEAVE");
				return result("ABSENT", "V", null, null, 0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO, anomalies);
			}
			anomalies.add(firstIn == null ? "MISSING_IN" : "MISSING_OUT");
			return result("INCOMPLETE", "V", firstIn, lastOut, 0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO, anomalies);
		}

		Duration tolerance = Duration.ofMinutes(shift.toleranceMinutes());
		int rawLate = firstIn.isAfter(s.plus(tolerance)) ? minutes(s, firstIn) : 0;
		int rawEarly = lastOut.isBefore(e.minus(tolerance)) ? minutes(lastOut, e) : 0;
		int excusedLate = Math.min(rawLate, in.excusedLateMinutes()), excusedEarly = Math.min(rawEarly, in.excusedEarlyMinutes());
		// Trong ngưỡng cho phép được tính như vào/ra đúng giờ; phần đã có đơn LATE/EARLY được hoàn lại.
		Instant effIn = rawLate == 0 ? min(firstIn, s) : firstIn.minus(Duration.ofMinutes(excusedLate));
		Instant effOut = rawEarly == 0 ? max(lastOut, e) : lastOut.plus(Duration.ofMinutes(excusedEarly));
		int regular = Math.min(net, Math.max(0, overlap(effIn, effOut, s, e) - breakOverlap(effIn, effOut, s, e, shift.breakMinutes())));

		int extra = Math.max(0, minutes(firstIn, s)) + Math.max(0, minutes(e, lastOut));
		int ot = Math.min(in.approvedOtMinutes(), extra);
		if (extra - ot >= UNAPPROVED_OT_ALERT_MINUTES) anomalies.add("OT_WITHOUT_REQUEST");
		double ratio = (double) regular / net;
		BigDecimal units = ratio >= FULL_DAY_RATIO ? BigDecimal.ONE : ratio >= HALF_DAY_RATIO ? new BigDecimal("0.5") : BigDecimal.ZERO;
		if (units.signum() == 0) anomalies.add("LOW_HOURS");
		String code = units.signum() == 0 ? "V" : units.compareTo(BigDecimal.ONE) == 0 ? "X" : "X/2";
		return result("PRESENT", code, firstIn, lastOut, regular, rawLate - excusedLate, rawEarly - excusedEarly,
				nightMinutes(firstIn, lastOut, in.zone()), ot, 0, 0, units, anomalies);
	}

	private static Result leaveDay(Input in, Instant firstIn, Instant lastOut, List<String> anomalies) {
		String kind = in.leaveKind();
		String code = switch (kind) { case "ANNUAL" -> "P"; case "UNPAID" -> "KL"; case "STATUTORY" -> "CĐ"; default -> "CT"; };
		// Chỉ ngày làm việc theo lịch mới được tính công nghỉ hưởng lương; nghỉ vào ngày nghỉ/lễ không cộng thêm.
		boolean paid = !kind.equals("UNPAID") && in.shift() != null && in.dayType() == DayType.WORKDAY;
		return result("LEAVE", code, firstIn, lastOut, 0, 0, 0, 0, 0, 0, 0, paid ? BigDecimal.ONE : BigDecimal.ZERO, anomalies);
	}

	/** Ngày nghỉ/lễ: không có công chuẩn, toàn bộ thời gian có mặt là làm thêm và chỉ tính khi có đơn OT. */
	private static Result nonWorkingDay(Input in, Instant firstIn, Instant lastOut, boolean complete, List<String> anomalies) {
		boolean holiday = in.dayType() == DayType.HOLIDAY;
		int ot = 0, night = 0;
		if (firstIn != null || lastOut != null) {
			if (!complete) {
				Instant dayEnd = in.date().plusDays(1).atStartOfDay(in.zone()).toInstant().plus(Duration.ofHours(2));
				if (in.now() == null || !in.now().isBefore(dayEnd)) anomalies.add(firstIn == null ? "MISSING_IN" : "MISSING_OUT");
			} else {
				int span = minutes(firstIn, lastOut);
				ot = Math.min(in.approvedOtMinutes(), span);
				if (span - ot >= UNAPPROVED_OT_ALERT_MINUTES) anomalies.add("OT_WITHOUT_REQUEST");
				night = nightMinutes(firstIn, lastOut, in.zone());
			}
		}
		return result(holiday ? "HOLIDAY" : "REST", holiday ? "L" : "OFF", firstIn, lastOut, 0, 0, 0, night, 0,
				holiday ? 0 : ot, holiday ? ot : 0, holiday ? BigDecimal.ONE : BigDecimal.ZERO, anomalies);
	}

	private static Result result(String status, String code, Instant in, Instant out, int worked, int late, int early,
			int night, int otWeekday, int otRest, int otHoliday, BigDecimal units, List<String> anomalies) {
		return new Result(status, code, in, out, worked, late, early, night, otWeekday, otRest, otHoliday, units, List.copyOf(anomalies));
	}

	/** Phút có mặt trong khung 22:00–06:00 theo giờ địa phương, quét từng đêm mà khoảng log chạm tới. */
	static int nightMinutes(Instant from, Instant to, ZoneId zone) {
		int total = 0;
		LocalDate day = from.atZone(zone).toLocalDate().minusDays(1);
		LocalDate last = to.atZone(zone).toLocalDate();
		for (; !day.isAfter(last); day = day.plusDays(1))
			total += overlap(from, to, day.atTime(NIGHT_START).atZone(zone).toInstant(), day.plusDays(1).atTime(NIGHT_END).atZone(zone).toInstant());
		return total;
	}

	/** Giờ nghỉ giữa ca đặt ở chính giữa ca; chỉ trừ phần giờ nghỉ mà khoảng có mặt thực sự bao phủ. */
	private static int breakOverlap(Instant from, Instant to, Instant s, Instant e, int breakMinutes) {
		if (breakMinutes <= 0) return 0;
		Instant mid = midpoint(s, e);
		return overlap(from, to, mid.minus(Duration.ofSeconds(breakMinutes * 30L)), mid.plus(Duration.ofSeconds(breakMinutes * 30L)));
	}
	private static int overlap(Instant a1, Instant a2, Instant b1, Instant b2) {
		Instant start = max(a1, b1), end = min(a2, b2);
		return end.isAfter(start) ? minutes(start, end) : 0;
	}
	private static int minutes(Instant from, Instant to) { return (int) Duration.between(from, to).toMinutes(); }
	private static Instant midpoint(Instant a, Instant b) { return a.plus(Duration.between(a, b).dividedBy(2)); }
	private static Instant max(Instant a, Instant b) { return a.isAfter(b) ? a : b; }
	private static Instant min(Instant a, Instant b) { return a.isBefore(b) ? a : b; }
}
