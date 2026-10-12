package vn.crewlink.notification.internal;

import java.util.UUID;

public record PushTokenRequest(String token, String userAgent, UUID userId) {
}
