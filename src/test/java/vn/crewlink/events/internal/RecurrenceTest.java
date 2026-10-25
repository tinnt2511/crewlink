package vn.crewlink.events.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecurrenceTest {
	private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final Duration HOUR = Duration.ofHours(1);

	private static Instant at(int year, int month, int day, int hour) {
		return LocalDateTime.of(year, month, day, hour, 0).atZone(VN).toInstant();
	}

	@Test void weeklyCountStopsAfterLimitAndKeepsLocalTime() {
		Recurrence weekly = Recurrence.parse("FREQ=WEEKLY;COUNT=4");
		List<Instant> starts = weekly.starts(at(2026, 11, 2, 9), HOUR, VN, at(2026, 11, 1, 0), at(2027, 1, 1, 0));
		assertThat(starts).containsExactly(at(2026, 11, 2, 9), at(2026, 11, 9, 9), at(2026, 11, 16, 9), at(2026, 11, 23, 9));
	}

	@Test void onlyOccurrencesInsideTheRangeAreReturned() {
		Recurrence daily = Recurrence.parse("FREQ=DAILY;INTERVAL=2;UNTIL=20261130");
		List<Instant> starts = daily.starts(at(2026, 11, 1, 9), HOUR, VN, at(2026, 11, 4, 0), at(2026, 11, 8, 0));
		assertThat(starts).containsExactly(at(2026, 11, 5, 9), at(2026, 11, 7, 9));
	}

	@Test void untilIsInclusiveAndMonthlyDoesNotDrift() {
		Recurrence monthly = Recurrence.parse("FREQ=MONTHLY;UNTIL=20270331");
		List<Instant> starts = monthly.starts(at(2027, 1, 31, 9), HOUR, VN, at(2027, 1, 1, 0), at(2027, 12, 1, 0));
		// Tháng 2 không có ngày 31 thì về cuối tháng, tháng 3 quay lại ngày 31 vì luôn tính từ buổi đầu.
		assertThat(starts).containsExactly(at(2027, 1, 31, 9), at(2027, 2, 28, 9), at(2027, 3, 31, 9));
	}

	@Test void occurrenceStillRunningAtRangeStartIsIncluded() {
		Recurrence daily = Recurrence.parse("FREQ=DAILY;COUNT=3");
		List<Instant> starts = daily.starts(at(2026, 11, 1, 9), Duration.ofHours(3), VN, at(2026, 11, 2, 10), at(2026, 11, 2, 11));
		assertThat(starts).containsExactly(at(2026, 11, 2, 9));
	}

	@Test void ruleRoundTripsToCanonicalForm() {
		assertThat(Recurrence.parse("freq=weekly;interval=2;count=5").toRule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2;COUNT=5");
		assertThat(Recurrence.parse("FREQ=DAILY;UNTIL=20261231T235959Z").toRule()).isEqualTo("FREQ=DAILY;UNTIL=20261231");
		assertThat(Recurrence.parse(null)).isNull();
		assertThat(Recurrence.parse("  ")).isNull();
	}

	@Test void rejectsUnsupportedOrIncompleteRules() {
		assertThatThrownBy(() -> Recurrence.parse("FREQ=YEARLY;COUNT=2")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=WEEKLY")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=WEEKLY;COUNT=2;UNTIL=20261231")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=WEEKLY;BYDAY=MO;COUNT=2")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=DAILY;COUNT=0")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=DAILY;COUNT=501")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Recurrence.parse("FREQ=DAILY;UNTIL=2026-12-31")).isInstanceOf(IllegalArgumentException.class);
	}
}
