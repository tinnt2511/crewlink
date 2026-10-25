package vn.crewlink.events.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tập con của RRULE (RFC 5545) đủ cho lịch họp: {@code FREQ=DAILY|WEEKLY|MONTHLY}, {@code INTERVAL}, và một trong
 * {@code COUNT} hoặc {@code UNTIL=yyyyMMdd}. Tự viết thay vì thêm thư viện iCal vì chỉ cần chừng này và tránh đổi pom chung.
 * Buổi thứ i luôn tính từ buổi đầu (không cộng dồn) để lặp theo tháng không bị trôi ngày.
 */
final class Recurrence {
	enum Freq { DAILY, WEEKLY, MONTHLY }

	static final int MAX_COUNT = 500;
	private static final int MAX_ITERATIONS = 1000;
	private static final Set<String> KEYS = Set.of("FREQ", "INTERVAL", "COUNT", "UNTIL");

	final Freq freq;
	final int interval;
	final Integer count;
	final LocalDate until;

	private Recurrence(Freq freq, int interval, Integer count, LocalDate until) {
		this.freq = freq; this.interval = interval; this.count = count; this.until = until;
	}

	/** Null khi không lặp. Ném IllegalArgumentException (400) khi quy tắc sai. */
	static Recurrence parse(String rule) {
		if (rule == null || rule.isBlank()) return null;
		Map<String, String> parts = new HashMap<>();
		for (String part : rule.strip().toUpperCase().split(";")) {
			String[] kv = part.split("=", 2);
			if (kv.length != 2 || !KEYS.contains(kv[0]) || parts.put(kv[0], kv[1]) != null)
				throw new IllegalArgumentException("Quy tắc lặp không hợp lệ: " + rule);
		}
		Freq freq;
		try { freq = Freq.valueOf(parts.getOrDefault("FREQ", "")); }
		catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Chỉ hỗ trợ lặp hằng ngày, hằng tuần hoặc hằng tháng"); }
		int interval = parts.containsKey("INTERVAL") ? number(parts.get("INTERVAL"), 1, 99) : 1;
		Integer count = parts.containsKey("COUNT") ? number(parts.get("COUNT"), 1, MAX_COUNT) : null;
		LocalDate until = null;
		if (parts.containsKey("UNTIL")) {
			String value = parts.get("UNTIL");
			try { until = LocalDate.parse(value.length() >= 8 ? value.substring(0, 8) : value, DateTimeFormatter.BASIC_ISO_DATE); }
			catch (DateTimeParseException ex) { throw new IllegalArgumentException("Ngày kết thúc lặp không hợp lệ"); }
		}
		if ((count == null) == (until == null))
			throw new IllegalArgumentException("Sự kiện lặp phải chọn một trong: số lần lặp hoặc ngày kết thúc");
		return new Recurrence(freq, interval, count, until);
	}

	private static int number(String value, int min, int max) {
		try {
			int n = Integer.parseInt(value);
			if (n >= min && n <= max) return n;
		} catch (NumberFormatException ignored) {
			// rơi xuống lỗi chung bên dưới
		}
		throw new IllegalArgumentException("Giá trị lặp phải trong khoảng " + min + "–" + max);
	}

	String toRule() {
		return "FREQ=" + freq + (interval > 1 ? ";INTERVAL=" + interval : "")
				+ (count != null ? ";COUNT=" + count : ";UNTIL=" + until.format(DateTimeFormatter.BASIC_ISO_DATE));
	}

	/** Giờ bắt đầu gốc của các buổi có [start, start + duration) giao với [from, to), theo thứ tự tăng dần. */
	List<Instant> starts(Instant first, Duration duration, ZoneId zone, Instant from, Instant to) {
		List<Instant> result = new ArrayList<>();
		ZonedDateTime base = first.atZone(zone);
		for (int i = 0; i < MAX_ITERATIONS; i++) {
			if (count != null && i >= count) break;
			long step = (long) i * interval;
			ZonedDateTime occurrence = switch (freq) {
				case DAILY -> base.plusDays(step);
				case WEEKLY -> base.plusWeeks(step);
				case MONTHLY -> base.plusMonths(step);
			};
			if (until != null && occurrence.toLocalDate().isAfter(until)) break;
			Instant start = occurrence.toInstant();
			if (!start.isBefore(to)) break;
			if (start.plus(duration).isAfter(from)) result.add(start);
		}
		return result;
	}
}
