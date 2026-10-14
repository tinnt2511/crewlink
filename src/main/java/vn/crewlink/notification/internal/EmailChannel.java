package vn.crewlink.notification.internal;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Chỉ bật khi cấu hình `spring.mail.host` và `crewlink.notification.email.from`; nội dung không chứa số liệu lương. */
@Component
class EmailChannel implements NotificationChannel {
	private final ObjectProvider<JavaMailSender> sender;
	private final String from, baseUrl;
	EmailChannel(ObjectProvider<JavaMailSender> sender, @Value("${crewlink.notification.email.from:}") String from,
			@Value("${crewlink.notification.app-base-url:}") String baseUrl) {
		this.sender = sender; this.from = from; this.baseUrl = baseUrl;
	}
	@Override public String code() { return "EMAIL"; }
	@Override public boolean available() { return !from.isBlank() && sender.getIfAvailable() != null; }
	@Override public boolean canReach(Outbound m) { return m.email() != null && !m.email().isBlank(); }
	@Override public void send(Outbound m) {
		SimpleMailMessage mail = new SimpleMailMessage();
		mail.setFrom(from); mail.setTo(m.email()); mail.setSubject(m.title());
		mail.setText(m.body() + (m.link() != null && !baseUrl.isBlank() ? "\n\n" + baseUrl + m.link() : ""));
		sender.getObject().send(mail);
	}
}
