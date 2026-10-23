package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.employee.EmployeeQuery;

/**
 * Tín hiệu chấm công đáng xem lại, chỉ từ dữ liệu đã có (không lưu thêm thiết bị hay vị trí):
 * <ul>
 * <li>{@code SAME_COORDINATES}: nhiều nhân viên chấm GPS trong cùng một khoảng ngắn với tọa độ trùng khít từng chữ số. Điện thoại thật luôn lệch vài mét,
 * nên trùng khít thường là cùng một máy hoặc vị trí giả.</li>
 * <li>{@code SITE_JUMP}: cùng một nhân viên chấm ở hai công trình khác nhau cách nhau chưa tới {@code jumpMinutes} phút.</li>
 * </ul>
 * Đây là tín hiệu để HR hỏi lại, không phải kết luận gian lận; kết quả không trả tọa độ. Log đã hủy được loại sẵn.
 */
@Service
class PunchAnomalyService {
	static final int MAX_DAYS = 31;
	static final Duration SAME_COORDINATE_WINDOW = Duration.ofMinutes(2);

	record Anomaly(String kind, Instant at, List<Person> people, UUID workSiteId, UUID otherWorkSiteId, long gapSeconds) {}
	record Person(UUID employeeId, String code, String fullName) {}

	private final AttendancePunchRepository punches;
	private final AttendanceAccess access;
	private final EmployeeQuery employees;
	PunchAnomalyService(AttendancePunchRepository punches, AttendanceAccess access, EmployeeQuery employees) { this.punches = punches; this.access = access; this.employees = employees; }

	@Transactional(readOnly = true)
	List<Anomaly> report(UUID tenantId, LocalDate from, LocalDate to, int jumpMinutes) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		if (from == null || to == null || to.isBefore(from) || from.plusDays(MAX_DAYS).isBefore(to)) throw new IllegalArgumentException("Khoảng ngày không hợp lệ (tối đa " + (MAX_DAYS + 1) + " ngày)");
		if (jumpMinutes < 1 || jumpMinutes > 120) throw new IllegalArgumentException("Số phút giữa hai công trình phải từ 1 đến 120");
		ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
		List<AttendancePunch> rows = punches.findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
				tenantId, from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant());
		List<Anomaly> found = detect(rows, Duration.ofMinutes(jumpMinutes));
		Set<UUID> ids = new HashSet<>();
		found.forEach(a -> a.people().forEach(p -> ids.add(p.employeeId())));
		Map<UUID, EmployeeQuery.Summary> names = employees.summaries(ids).stream().filter(s -> tenantId.equals(s.tenantId())).collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s, (a, b) -> a));
		return found.stream().map(a -> new Anomaly(a.kind(), a.at(), a.people().stream().map(p -> {
			var s = names.get(p.employeeId());
			return s == null ? p : new Person(p.employeeId(), s.code(), s.fullName());
		}).toList(), a.workSiteId(), a.otherWorkSiteId(), a.gapSeconds())).toList();
	}

	/** Thuần tính toán trên danh sách log đã sắp theo thời gian; tách ra để kiểm thử không cần CSDL. */
	static List<Anomaly> detect(List<AttendancePunch> rows, Duration jumpWindow) {
		List<Anomaly> out = new ArrayList<>();
		// SAME_COORDINATES: gom log GPS theo tọa độ, rồi tìm nhân viên khác nhau trong cửa sổ ngắn.
		Map<String, List<AttendancePunch>> byCoordinate = new HashMap<>();
		for (AttendancePunch p : rows) {
			if (!"GPS".equals(p.getSource()) || p.getLatitude() == null || p.getLongitude() == null) continue;
			byCoordinate.computeIfAbsent(p.getLatitude().toPlainString() + "," + p.getLongitude().toPlainString(), k -> new ArrayList<>()).add(p);
		}
		for (List<AttendancePunch> group : byCoordinate.values()) {
			for (int i = 0; i < group.size(); i++) {
				AttendancePunch first = group.get(i);
				Set<UUID> people = new java.util.LinkedHashSet<>(List.of(first.getEmployeeId()));
				int j = i + 1;
				for (; j < group.size() && Duration.between(first.getOccurredAt(), group.get(j).getOccurredAt()).compareTo(SAME_COORDINATE_WINDOW) <= 0; j++) people.add(group.get(j).getEmployeeId());
				if (people.size() >= 2) {
					out.add(new Anomaly("SAME_COORDINATES", first.getOccurredAt(), people.stream().map(id -> new Person(id, null, null)).toList(), first.getWorkSiteId(), null, 0));
					i = j - 1; // mỗi cụm báo một lần
				}
			}
		}
		// SITE_JUMP: hai log liên tiếp của một nhân viên ở hai công trình khác nhau, cách nhau chưa tới jumpWindow.
		Map<UUID, AttendancePunch> last = new HashMap<>();
		for (AttendancePunch p : rows) {
			if (p.getWorkSiteId() == null) continue;
			AttendancePunch prev = last.put(p.getEmployeeId(), p);
			if (prev == null || prev.getWorkSiteId().equals(p.getWorkSiteId())) continue;
			Duration gap = Duration.between(prev.getOccurredAt(), p.getOccurredAt());
			if (gap.compareTo(jumpWindow) < 0) out.add(new Anomaly("SITE_JUMP", p.getOccurredAt(), List.of(new Person(p.getEmployeeId(), null, null)), prev.getWorkSiteId(), p.getWorkSiteId(), gap.toSeconds()));
		}
		out.sort(Comparator.comparing(Anomaly::at));
		return out;
	}
}
