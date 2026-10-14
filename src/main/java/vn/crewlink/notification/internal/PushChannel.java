package vn.crewlink.notification.internal;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import vn.crewlink.notification.PushGateway;

/** Gửi tới mọi thiết bị đã đăng ký của người dùng qua {@link PushGateway}; không có gateway thì kênh tắt. */
@Component
class PushChannel implements NotificationChannel {
	private final ObjectProvider<PushGateway> gateway;
	private final NotificationDeviceRepository devices;
	PushChannel(ObjectProvider<PushGateway> gateway, NotificationDeviceRepository devices) { this.gateway = gateway; this.devices = devices; }
	@Override public String code() { return "PUSH"; }
	@Override public boolean available() { return gateway.getIfAvailable() != null; }
	@Override public boolean canReach(Outbound m) { return !devices.findByUserId(m.userId()).isEmpty(); }
	@Override public void send(Outbound m) throws Exception {
		Exception last = null;
		int ok = 0;
		for (NotificationDevice device : devices.findByUserId(m.userId())) {
			try { gateway.getObject().send(device.getPlatform(), device.getToken(), m.title(), m.body(), m.link()); ok++; }
			catch (Exception ex) { last = ex; }
		}
		// Có ít nhất một thiết bị nhận được thì coi là đã gửi; token hỏng của thiết bị cũ không làm hỏng cả bản giao.
		if (ok == 0 && last != null) throw last;
	}
}
