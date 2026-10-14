package vn.crewlink.integration.internal;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Điểm đầu cuối giao thức ADMS/iclock mà máy ZKTeco tự gọi (đường dẫn cố định, không dùng JWT, response text/plain).
 * Chỉ máy đã đăng ký (số serial) và đúng IP cho phép mới được phục vụ.
 */
@RestController
@RequestMapping("/iclock")
class ZkIclockController {
	private final ZkReceiverService receiver;
	ZkIclockController(ZkReceiverService receiver) { this.receiver = receiver; }

	private static ResponseEntity<String> text(HttpStatus status, String body) {
		return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN).body(body);
	}
	private static final ResponseEntity<String> DENIED = text(HttpStatus.FORBIDDEN, "Unauthorized");

	@GetMapping("/cdata")
	ResponseEntity<String> handshake(@RequestParam(name = "SN", required = false) String sn, HttpServletRequest request) {
		return receiver.authorize(sn, request.getRemoteAddr()).map(d -> text(HttpStatus.OK, receiver.handshake(d))).orElse(DENIED);
	}

	@PostMapping("/cdata")
	ResponseEntity<String> push(@RequestParam(name = "SN", required = false) String sn,
			@RequestParam(name = "table", required = false) String table, @RequestBody(required = false) byte[] body,
			HttpServletRequest request) {
		return receiver.authorize(sn, request.getRemoteAddr()).map(device -> {
			// Chỉ log chấm công được xử lý; OPERLOG/USERINFO/ảnh chấm công được xác nhận nhưng bỏ qua (không lưu sinh trắc).
			if (!"ATTLOG".equalsIgnoreCase(table)) return text(HttpStatus.OK, "OK");
			int handled = receiver.receiveAttendance(device, body == null ? "" : new String(body, StandardCharsets.UTF_8));
			return text(HttpStatus.OK, "OK:" + handled);
		}).orElse(DENIED);
	}

	@GetMapping("/getrequest")
	ResponseEntity<String> commands(@RequestParam(name = "SN", required = false) String sn, HttpServletRequest request) {
		return receiver.authorize(sn, request.getRemoteAddr()).map(d -> text(HttpStatus.OK, "OK")).orElse(DENIED);
	}

	@PostMapping("/devicecmd")
	ResponseEntity<String> commandResult(@RequestParam(name = "SN", required = false) String sn, HttpServletRequest request) {
		return receiver.authorize(sn, request.getRemoteAddr()).map(d -> text(HttpStatus.OK, "OK")).orElse(DENIED);
	}
}
