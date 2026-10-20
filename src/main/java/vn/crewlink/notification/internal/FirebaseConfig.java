package vn.crewlink.notification.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Đăng ký FirebaseProperties cả khi Firebase tắt: endpoint push-config vẫn cần đọc để trả enabled = false. */
@Configuration
@EnableConfigurationProperties(FirebaseProperties.class)
class FirebaseConfig {
}
