package vn.crewlink.chat.internal;

import java.util.UUID;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Xác thực ở tầng STOMP vì handshake /ws được permitAll (trình duyệt không gắn header được khi mở WebSocket):
 * <ul>
 *   <li>CONNECT: header {@code Authorization: Bearer <jwt>} — cùng access token của /api/auth/login.
 *       Không kiểm permission: mọi tài khoản đăng nhập được đều chat được.</li>
 *   <li>SEND / SUBSCRIBE: bắt buộc đã CONNECT thành công.</li>
 *   <li>SUBSCRIBE: chỉ địa chỉ riêng /user/..., không nghe lén hàng đợi người khác.</li>
 * </ul>
 * Token chỉ kiểm tra lúc CONNECT; kết nối mở lâu hơn hạn token vẫn sống tới khi client ngắt.
 */
@Component
class ChatStompAuthInterceptor implements ChannelInterceptor {

	private static final String BEARER = "Bearer ";

	private final JwtDecoder jwtDecoder;

	ChatStompAuthInterceptor(JwtDecoder jwtDecoder) {
		this.jwtDecoder = jwtDecoder;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
		if (accessor == null || accessor.getCommand() == null) {
			return message;
		}
		StompCommand command = accessor.getCommand();
		if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
			accessor.setUser(new ChatPrincipal(authenticate(accessor.getFirstNativeHeader("Authorization"))));
		} else if (StompCommand.SEND.equals(command) || StompCommand.SUBSCRIBE.equals(command)) {
			if (accessor.getUser() == null) {
				throw new MessageDeliveryException("Kết nối WebSocket chưa xác thực");
			}
			if (StompCommand.SUBSCRIBE.equals(command)) {
				String destination = accessor.getDestination();
				if (destination == null || !destination.startsWith("/user/")) {
					throw new MessageDeliveryException("Chỉ được đăng ký địa chỉ /user/...");
				}
			}
		}
		return message;
	}

	private UUID authenticate(String header) {
		if (header == null || !header.startsWith(BEARER)) {
			throw new MessageDeliveryException("Thiếu access token");
		}
		Jwt jwt;
		try {
			jwt = jwtDecoder.decode(header.substring(BEARER.length()).strip());
		} catch (JwtException e) {
			throw new MessageDeliveryException("Access token không hợp lệ hoặc đã hết hạn");
		}
		return UUID.fromString(jwt.getSubject());
	}
}
