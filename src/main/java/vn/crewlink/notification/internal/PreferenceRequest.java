package vn.crewlink.notification.internal;

import java.util.UUID;

public record PreferenceRequest(Boolean inAppEnabled, Boolean mailEnabled, Boolean pushEnabled, UUID userId) {
}
