package vn.crewlink.chat.internal;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ChatConfig {

	/** Đặt tên riêng để không đụng bean Clock của module khác; test thay bằng Clock.fixed khi cần cố định thời gian. */
	@Bean("chatClock")
	Clock chatClock() {
		return Clock.systemUTC();
	}
}
