package vn.crewlink.chat.internal;

import java.security.Principal;
import java.util.UUID;

/** getName() = user id: Spring dùng tên principal để định tuyến /user/{name}/queue/... tới đúng kết nối. */
record ChatPrincipal(UUID userId) implements Principal {

	@Override
	public String getName() {
		return userId.toString();
	}

	static UUID userIdOf(Principal principal) {
		if (principal == null) {
			throw new IllegalStateException("Kết nối WebSocket chưa xác thực");
		}
		if (principal instanceof ChatPrincipal chatPrincipal) {
			return chatPrincipal.userId();
		}
		return UUID.fromString(principal.getName());
	}
}
