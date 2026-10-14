package vn.crewlink.attendance.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.crewlink.attendance.internal.DailyCalculator.DayType;
import vn.crewlink.attendance.internal.DailyCalculator.Input;
import vn.crewlink.attendance.internal.DailyCalculator.Punch;
import vn.crewlink.attendance.internal.DailyCalculator.Result;
import vn.crewlink.attendance.internal.DailyCalculator.Shift;

class DailyCalculatorTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final LocalDate DAY = LocalDate.of(2026, 9, 14); // thứ Hai
	private static final Shift OFFICE = new Shift(LocalTime.of(8, 0), LocalTime.of(17, 0), 60, 5);
	private static final Shift NIGHT = new Shift(LocalTime.of(22, 0), LocalTime.of(6, 0), 0, 0);
	private static final Instant LATER = Instant.parse("2026-12-01T00:00:00Z");

	private static Instant at(int dayOffset, String time) {
		return DAY.plusDays(dayOffset).atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
	}
	private static Input input(DayType type, Shift shift, String leave, int ot, int late, int early, boolean explained, Punch... punches) {
		return new Input(DAY, ZONE, type, shift, new ArrayList<>(List.of(punches)), leave, ot, late, early, explained, LATER);
	}
	private static Input work(Punch... punches) { return input(DayType.WORKDAY, OFFICE, null, 0, 0, 0, false, punches); }
	private static Punch in(String time) { return new Punch(at(0, time), true); }
	private static Punch out(String time) { return new Punch(at(0, time), false); }

	@Test void fullDayAtShiftBoundsPaysOneUnitAndSubtractsBreak() {
		Result r = DailyCalculator.compute(work(in("07:55"), out("17:03")));
		assertThat(r.workedMinutes()).isEqualTo(480);
		assertThat(r.workCode()).isEqualTo("X");
		assertThat(r.paidUnits()).isEqualByComparingTo("1");
		assertThat(r.lateMinutes()).isZero();
		assertThat(r.anomalies()).isEmpty();
	}

	@Test void lateBeyondToleranceCountsWholeLatenessAndShortensWork() {
		Result r = DailyCalculator.compute(work(in("08:20"), out("17:00")));
		assertThat(r.lateMinutes()).isEqualTo(20);
		assertThat(r.workedMinutes()).isEqualTo(460);
		Result within = DailyCalculator.compute(work(in("08:04"), out("17:00")));
		assertThat(within.lateMinutes()).isZero();
		assertThat(within.workedMinutes()).isEqualTo(480);
	}

	@Test void approvedLateAndEarlyRequestsRestoreWorkedTime() {
		Result r = DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, null, 0, 20, 30, false, in("08:20"), out("16:30")));
		assertThat(r.lateMinutes()).isZero();
		assertThat(r.earlyMinutes()).isZero();
		assertThat(r.workedMinutes()).isEqualTo(480);
	}

	@Test void halfDayAndLowHours() {
		Result half = DailyCalculator.compute(work(in("08:00"), out("12:30")));
		assertThat(half.workedMinutes()).isEqualTo(240); // giờ nghỉ 12:00–13:00 chỉ bị trừ phần 12:00–12:30 đã có mặt
		assertThat(half.workCode()).isEqualTo("X/2");
		assertThat(half.earlyMinutes()).isEqualTo(270);
		Result low = DailyCalculator.compute(work(in("08:00"), out("10:00")));
		assertThat(low.paidUnits()).isEqualByComparingTo("0");
		assertThat(low.anomalies()).containsExactly("LOW_HOURS");
	}

	@Test void missingPunchesAreAnomaliesUnlessExplanationApproved() {
		assertThat(DailyCalculator.compute(work(in("08:00"))).anomalies()).containsExactly("MISSING_OUT");
		assertThat(DailyCalculator.compute(work(out("17:00"))).anomalies()).containsExactly("MISSING_IN");
		Result absent = DailyCalculator.compute(work());
		assertThat(absent.status()).isEqualTo("ABSENT");
		assertThat(absent.anomalies()).containsExactly("ABSENT_NO_LEAVE");
		Result explained = DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, null, 0, 0, 0, true, in("08:00")));
		assertThat(explained.anomalies()).isEmpty();
		assertThat(explained.paidUnits()).isEqualByComparingTo("1");
	}

	@Test void runningShiftIsPendingNotAnomaly() {
		Input today = new Input(DAY, ZONE, DayType.WORKDAY, OFFICE, List.of(in("08:00")), null, 0, 0, 0, false, at(0, "12:00"));
		Result r = DailyCalculator.compute(today);
		assertThat(r.status()).isEqualTo("PENDING");
		assertThat(r.anomalies()).isEmpty();
	}

	@Test void overtimeIsCappedByApprovalAndUnapprovedExtraIsFlagged() {
		Result approved = DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, null, 120, 0, 0, false, in("08:00"), out("19:00")));
		assertThat(approved.otWeekdayMinutes()).isEqualTo(120);
		assertThat(approved.anomalies()).isEmpty();
		Result partial = DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, null, 60, 0, 0, false, in("08:00"), out("19:00")));
		assertThat(partial.otWeekdayMinutes()).isEqualTo(60);
		assertThat(partial.anomalies()).containsExactly("OT_WITHOUT_REQUEST");
		Result none = DailyCalculator.compute(work(in("08:00"), out("17:20")));
		assertThat(none.otWeekdayMinutes()).isZero();
		assertThat(none.anomalies()).isEmpty(); // 20 phút < ngưỡng báo
		Result noRequest = DailyCalculator.compute(work(in("08:00"), out("18:00")));
		assertThat(noRequest.anomalies()).containsExactly("OT_WITHOUT_REQUEST");
	}

	@Test void overnightShiftBelongsToStartDayAndCountsNightMinutes() {
		Input night = new Input(DAY, ZONE, DayType.WORKDAY, NIGHT, List.of(in("21:58"), new Punch(at(1, "06:02"), false)),
				null, 0, 0, 0, false, LATER);
		Result r = DailyCalculator.compute(night);
		assertThat(r.workedMinutes()).isEqualTo(480);
		assertThat(r.nightMinutes()).isEqualTo(480);
		assertThat(r.workCode()).isEqualTo("X");
		assertThat(DailyCalculator.nightMinutes(at(0, "20:00"), at(0, "23:00"), ZONE)).isEqualTo(60);
	}

	@Test void restDayAndHolidayWorkOnlyCountsAsApprovedOvertime() {
		Result rest = DailyCalculator.compute(input(DayType.REST, null, null, 240, 0, 0, false, in("08:00"), out("12:00")));
		assertThat(rest.status()).isEqualTo("REST");
		assertThat(rest.otRestMinutes()).isEqualTo(240);
		assertThat(rest.paidUnits()).isEqualByComparingTo("0");
		Result holiday = DailyCalculator.compute(input(DayType.HOLIDAY, null, null, 0, 0, 0, false, in("08:00"), out("12:00")));
		assertThat(holiday.workCode()).isEqualTo("L");
		assertThat(holiday.paidUnits()).isEqualByComparingTo("1");
		assertThat(holiday.otHolidayMinutes()).isZero();
		assertThat(holiday.anomalies()).containsExactly("OT_WITHOUT_REQUEST");
		Result idle = DailyCalculator.compute(input(DayType.REST, null, null, 0, 0, 0, false));
		assertThat(idle.anomalies()).isEmpty();
	}

	@Test void leaveGivesCodeAndPaidUnitOnlyForPaidLeaveOnWorkday() {
		assertThat(DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, "ANNUAL", 0, 0, 0, false)).workCode()).isEqualTo("P");
		assertThat(DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, "ANNUAL", 0, 0, 0, false)).paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
		assertThat(DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, "UNPAID", 0, 0, 0, false)).paidUnits()).isEqualByComparingTo("0");
		assertThat(DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, "BUSINESS_TRIP", 0, 0, 0, false)).workCode()).isEqualTo("CT");
		assertThat(DailyCalculator.compute(input(DayType.REST, null, "ANNUAL", 0, 0, 0, false)).paidUnits()).isEqualByComparingTo("0");
		assertThat(DailyCalculator.compute(input(DayType.WORKDAY, OFFICE, "ANNUAL", 0, 0, 0, false)).anomalies()).isEmpty();
	}

	@Test void windowsOfAdjacentDaysDoNotOverlapAndCoverOvernightTail() {
		Instant[] today = DailyCalculator.window(DAY, ZONE, NIGHT, NIGHT, NIGHT);
		Instant[] tomorrow = DailyCalculator.window(DAY.plusDays(1), ZONE, NIGHT, NIGHT, NIGHT);
		assertThat(today[1]).isBeforeOrEqualTo(tomorrow[0]); // không chồng lấn
		assertThat(at(1, "06:02")).isBetween(today[0], today[1]);
		Instant[] restDay = DailyCalculator.window(DAY.plusDays(1), ZONE, null, NIGHT, null);
		assertThat(restDay[0]).isAfterOrEqualTo(at(1, "06:00")); // đuôi ca đêm hôm trước không bị tính cho ngày nghỉ
		assertThat(restDay[1]).isEqualTo(DAY.plusDays(2).atStartOfDay(ZONE).toInstant());
	}
}
