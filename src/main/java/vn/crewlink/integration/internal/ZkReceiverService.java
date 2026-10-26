package vn.crewlink.integration.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import vn.crewlink.attendance.AttendanceIngest;
import vn.crewlink.attendance.AttendanceReportQuery;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.SettingService;

/**
 * Nhận log từ máy chấm công ZKTeco theo giao thức push ADMS/iclock. Cố ý KHÔNG đặt @Transactional ở đây:
 * mỗi dòng log được ghi và đưa vào chấm công trong transaction riêng, nên một dòng bị từ chối không làm mất
 * các dòng còn lại. Máy chỉ ngừng gửi lại khi nhận "OK", vì vậy lỗi nghiệp vụ được ghi thành sự kiện
 * REJECTED/UNMATCHED để HR xử lý thay vì trả lỗi cho máy.
 */
@Service
class ZkReceiverService {
	private static final Logger log = LoggerFactory.getLogger(ZkReceiverService.class);
	private static final Pattern LINE = Pattern.compile("^(\\S+)\\s+(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2})(?:\\s+(\\d+))?(?:\\s+(\\d+))?.*$");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final int MAX_LINES = 2000;
	/** Chấm ra trong khoảng này sau lần chấm vào gần nhất mới được xem là cùng ca (chế độ AUTO_TOGGLE). */
	private static final Duration TOGGLE_WINDOW = Duration.ofHours(16);
	private static final Duration ONLINE_WITHIN = Duration.ofMinutes(30);
	private final ZkDeviceRepository devices;
	private final ZkPinRepository pins;
	private final ZkEventRepository events;
	private final EmployeeQuery employees;
	private final AttendanceIngest attendance;
	private final AttendanceReportQuery attendanceQuery;
	private final SettingService settings;
	ZkReceiverService(ZkDeviceRepository devices, ZkPinRepository pins, ZkEventRepository events, EmployeeQuery employees,
			AttendanceIngest attendance, AttendanceReportQuery attendanceQuery, SettingService settings) {
		this.devices = devices; this.pins = pins; this.events = events; this.employees = employees;
		this.attendance = attendance; this.attendanceQuery = attendanceQuery; this.settings = settings;
	}

	static boolean online(ZkDevice d) { return d.getLastSeenAt() != null && d.getLastSeenAt().isAfter(Instant.now().minus(ONLINE_WITHIN)); }

	/** Máy lạ, bị tắt hoặc gọi từ IP ngoài danh sách cho phép đều bị từ chối như nhau để không lộ máy nào đã đăng ký. */
	Optional<ZkDevice> authorize(String serialNumber, String remoteAddress) {
		if (serialNumber == null || serialNumber.isBlank()) return Optional.empty();
		return devices.findBySerialNumber(serialNumber.trim()).filter(ZkDevice::isEnabled)
				.filter(d -> IpAllowList.allows(d.getAllowedIps(), remoteAddress));
	}

	String handshake(ZkDevice device) {
		device.seen(false); devices.save(device);
		return String.join("\n", "GET OPTION FROM: " + device.getSerialNumber(), "ATTLOGStamp=None", "OPERLOGStamp=9999", "ATTPHOTOStamp=None",
				"ErrorDelay=30", "Delay=10", "TransTimes=00:00;14:05", "TransInterval=1", "TransFlag=TransData AttLog",
				"Realtime=1", "Encrypt=0") + "\n";
	}

	/** @return số dòng đã xử lý (kể cả bị từ chối hoặc trùng) để máy biết đã nhận hết. */
	int receiveAttendance(ZkDevice device, String body) {
		device.seen(true); devices.save(device);
		if (body == null || body.isBlank()) return 0;
		String[] lines = body.split("\\r?\\n");
		int handled = 0;
		for (String line : lines) {
			if (line.isBlank()) continue;
			if (handled >= MAX_LINES) break;
			handled++;
			try { process(device, line.trim()); }
			catch (RuntimeException ex) { log.warn("Không xử lý được dòng log của máy {}: {}", device.getSerialNumber(), ex.toString()); }
		}
		return handled;
	}

	private void process(ZkDevice device, String line) {
		Matcher m = LINE.matcher(line);
		if (!m.matches()) { log.warn("Dòng log ZKTeco sai định dạng ở máy {}", device.getSerialNumber()); return; }
		String pin = m.group(1);
		LocalDateTime local;
		try { local = LocalDateTime.parse(m.group(2).replace('T', ' '), TIME); }
		catch (DateTimeParseException ex) { return; }
		int status = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
		int verify = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
		Instant at = local.atZone(zone(device)).toInstant();
		if (events.existsByDeviceIdAndPinAndOccurredAt(device.getId(), pin, at)) return; // máy gửi lại
		ZkEvent event = new ZkEvent(device.getTenantId(), device.getId(), pin, at, status, verify, line);
		resolve(device, event);
		try { events.save(event); }
		catch (DataIntegrityViolationException ex) { /* hai request cùng lúc gửi cùng dòng: dòng đầu đã thắng */ }
	}

	/** Ghép PIN với nhân viên rồi đưa vào chấm công; kết quả luôn được ghi vào event, không ném lỗi. */
	private void resolve(ZkDevice device, ZkEvent event) {
		Optional<EmployeeQuery.Summary> employee = employeeOf(device.getTenantId(), event.getPin());
		if (employee.isEmpty()) { event.outcome("UNMATCHED", null, null, "PIN " + event.getPin() + " chưa gắn với nhân viên"); return; }
		UUID employeeId = employee.get().id();
		try {
			String direction = direction(device, event, employeeId);
			UUID punch = attendance.ingest(new AttendanceIngest.ExternalPunch(device.getTenantId(), employeeId, device.getWorkSiteId(), "DEVICE",
					direction, "zk-" + device.getSerialNumber() + "-" + event.getPin() + "-" + event.getOccurredAt().getEpochSecond(),
					event.getOccurredAt(), null, null, null, null, device.getId()));
			event.outcome("ACCEPTED", employeeId, punch, direction);
		} catch (RuntimeException ex) {
			event.outcome("REJECTED", employeeId, null, ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
		}
	}

	private Optional<EmployeeQuery.Summary> employeeOf(UUID tenantId, String pin) {
		return pins.findByTenantIdAndPin(tenantId, pin).map(p -> employees.summary(p.getEmployeeId()))
				.or(() -> employees.findByCode(tenantId, pin));
	}

	/**
	 * STATUS dùng mã trạng thái của máy: 0/3/4 là vào, 1/2/5 là ra (vào/ra ca, nghỉ, làm thêm). Nhiều máy gửi 0 cho
	 * mọi lần chấm nên AUTO_TOGGLE đảo chiều so với lần chấm gần nhất trong 16 giờ.
	 */
	private String direction(ZkDevice device, ZkEvent event, UUID employeeId) {
		if (device.getDirectionMode().equals("STATUS")) {
			return switch (event.getStatusCode()) {
				case 0, 3, 4 -> "IN";
				case 1, 2, 5 -> "OUT";
				default -> throw new IllegalArgumentException("Mã trạng thái máy không hỗ trợ: " + event.getStatusCode());
			};
		}
		return attendanceQuery.lastDirection(device.getTenantId(), employeeId, event.getOccurredAt().minus(TOGGLE_WINDOW), event.getOccurredAt())
				.map(last -> last.equals("IN") ? "OUT" : "IN").orElse("IN");
	}

	/** Thử lại các log UNMATCHED sau khi HR gắn PIN; trả về số log được nhận vào chấm công. */
	int reprocessUnmatched(UUID tenantId) {
		int accepted = 0;
		for (ZkEvent event : events.findByTenantIdAndResultOrderByOccurredAt(tenantId, "UNMATCHED", PageRequest.of(0, 5000))) {
			ZkDevice device = devices.findById(event.getDeviceId()).orElse(null);
			if (device == null) continue;
			resolve(device, event);
			events.save(event);
			if (event.getResult().equals("ACCEPTED")) accepted++;
		}
		return accepted;
	}

	private ZoneId zone(ZkDevice device) {
		return ZoneId.of(device.getTimezone() != null ? device.getTimezone()
				: settings.getTenantSetting(device.getTenantId(), OrganizationSettings.COMPANY_TIMEZONE));
	}
}
