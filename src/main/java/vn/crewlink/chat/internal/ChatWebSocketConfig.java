package vn.crewlink.chat.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * WebSocket STOMP: client kết nối ws://host:8088/ws, gửi lên /app/chat.*, nhận về /user/queue/chat.*.
 *
 * <p>Cả app chỉ được có MỘT {@code @EnableWebSocketMessageBroker}: module khác cần WebSocket thì dùng chung
 * cấu hình này. Simple broker giữ hàng đợi trong RAM của một instance — chạy nhiều instance backend phía sau
 * load balancer thì phải chuyển sang broker relay (RabbitMQ/ActiveMQ) mới gửi được chéo instance.
 */
@Configuration
@EnableWebSocketMessageBroker
class ChatWebSocketConfig implements WebSocketMessageBrokerConfigurer {

	private final ChatStompAuthInterceptor authInterceptor;
	private final String[] allowedOrigins;

	ChatWebSocketConfig(ChatStompAuthInterceptor authInterceptor,
			@Value("${crewlink.chat.ws.allowed-origins:*}") String[] allowedOrigins) {
		this.authInterceptor = authInterceptor;
		this.allowedOrigins = allowedOrigins;
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		registry.addEndpoint("/ws").setAllowedOriginPatterns(allowedOrigins);
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry registry) {
		registry.enableSimpleBroker("/queue");
		registry.setApplicationDestinationPrefixes("/app");
		registry.setUserDestinationPrefix("/user");
	}

	@Override
	public void configureClientInboundChannel(ChannelRegistration registration) {
		registration.interceptors(authInterceptor);
	}
}
