package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record NotificationView(UUID id, UUID tenantId, String type, String title, String body, String link, boolean read, Instant createdAt) {}
record PreferencesView(boolean email, boolean zns, boolean push, Map<String, Boolean> channelAvailable) {}
record PreferencesRequest(boolean email, boolean zns, boolean push) {}
record DeviceRequest(@NotBlank @Pattern(regexp = "ANDROID|IOS|WEB") String platform, @NotBlank @Size(max = 500) String token) {}
record UnreadCount(long count) {}
