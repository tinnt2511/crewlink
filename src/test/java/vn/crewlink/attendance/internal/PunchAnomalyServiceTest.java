package vn.crewlink.attendance.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PunchAnomalyServiceTest {
	private final UUID tenant = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), siteX = UUID.randomUUID(), siteY = UUID.randomUUID();
	private final Instant t0 = Instant.parse("2026-10-23T01:00:00Z");

	private AttendancePunch punch(UUID emp, UUID site, String source, Instant at, String lat, String lng) {
		return new AttendancePunch(tenant, emp, site, source, "IN", UUID.randomUUID().toString(), at, lat == null ? null : new BigDecimal(lat), lng == null ? null : new BigDecimal(lng), null);
	}

	@Test
	void flagsDifferentEmployeesWithIdenticalCoordinatesInShortWindow() {
		var rows = List.of(punch(a, siteX, "GPS", t0, "10.7769000", "106.7009000"), punch(b, siteX, "GPS", t0.plusSeconds(30), "10.7769000", "106.7009000"));
		var out = PunchAnomalyService.detect(rows, Duration.ofMinutes(10));
		assertThat(out).hasSize(1);
		assertThat(out.getFirst().kind()).isEqualTo("SAME_COORDINATES");
		assertThat(out.getFirst().people()).hasSize(2);
	}

	@Test
	void ignoresSlightlyDifferentCoordinatesAndFarApartTimes() {
		var near = List.of(punch(a, siteX, "GPS", t0, "10.7769000", "106.7009000"), punch(b, siteX, "GPS", t0.plusSeconds(30), "10.7769012", "106.7009000"));
		var late = List.of(punch(a, siteX, "GPS", t0, "10.7769000", "106.7009000"), punch(b, siteX, "GPS", t0.plusSeconds(600), "10.7769000", "106.7009000"));
		assertThat(PunchAnomalyService.detect(near, Duration.ofMinutes(10))).isEmpty();
		assertThat(PunchAnomalyService.detect(late, Duration.ofMinutes(10))).isEmpty();
	}

	@Test
	void sameEmployeeRepeatingSameCoordinatesIsNotFlagged() {
		var rows = List.of(punch(a, siteX, "GPS", t0, "10.7769000", "106.7009000"), punch(a, siteX, "GPS", t0.plusSeconds(20), "10.7769000", "106.7009000"));
		assertThat(PunchAnomalyService.detect(rows, Duration.ofMinutes(10))).isEmpty();
	}

	@Test
	void flagsEmployeeAtTwoSitesWithinWindowOnly() {
		var quick = List.of(punch(a, siteX, "QR", t0, null, null), punch(a, siteY, "QR", t0.plusSeconds(120), null, null));
		var slow = List.of(punch(a, siteX, "QR", t0, null, null), punch(a, siteY, "QR", t0.plusSeconds(3600), null, null));
		var out = PunchAnomalyService.detect(quick, Duration.ofMinutes(10));
		assertThat(out).hasSize(1);
		assertThat(out.getFirst().kind()).isEqualTo("SITE_JUMP");
		assertThat(out.getFirst().gapSeconds()).isEqualTo(120);
		assertThat(PunchAnomalyService.detect(slow, Duration.ofMinutes(10))).isEmpty();
	}
}
