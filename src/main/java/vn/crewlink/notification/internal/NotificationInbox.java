package vn.crewlink.notification.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationInbox {

	private final NotificationHistoryRepository histories;
	private final NotificationPreferenceRepository preferences;
	private final NotificationMapper mapper;
	private final FirebaseGateway firebase;

	NotificationInbox(NotificationHistoryRepository histories, NotificationPreferenceRepository preferences,
			NotificationMapper mapper, FirebaseGateway firebase) {
		this.histories = histories;
		this.preferences = preferences;
		this.mapper = mapper;
		this.firebase = firebase;
	}

	@Transactional(readOnly = true)
	NotificationPage list(UUID tenantId, UUID userId, InboxStatus status, int page, int size) {
		if (page < 0 || size < 1 || size > 50) {
			throw new IllegalArgumentException("page/size không hợp lệ");
		}
		int offset = page * size;
		List<NotificationHistory> rows = histories.findInboxPage(tenantId, userId, status.name(), size + 1, offset);
		boolean hasMore = rows.size() > size;
		List<NotificationView> items = rows.stream().limit(size).map(mapper::toView).toList();
		return new NotificationPage(items, page, size, hasMore);
	}

	@Transactional(readOnly = true)
	long unreadCount(UUID tenantId, UUID userId) {
		return histories.countUnread(tenantId, userId);
	}

	@Transactional(readOnly = true)
	NotificationPreferenceView preference(UUID tenantId, UUID userId) {
		return preferences.findByTenantIdAndSubjectTypeAndSubjectId(tenantId, "USER", userId)
				.map(mapper::toView)
				.orElse(new NotificationPreferenceView(true, true, true));
	}

	@Transactional
	NotificationPreferenceView savePreference(UUID tenantId, UUID userId, boolean inApp, boolean mail, boolean push) {
		NotificationPreference preference = preferences
				.findByTenantIdAndSubjectTypeAndSubjectId(tenantId, "USER", userId)
				.orElseGet(() -> new NotificationPreference(tenantId, userId, inApp, mail, push));
		preference.replaceFlags(inApp, mail, push);
		return mapper.toView(preferences.save(preference));
	}

	void registerToken(UUID userId, String token, String userAgent) {
		firebase.upsertToken(userId, token, userAgent);
	}

	void deleteToken(String token) {
		firebase.deleteToken(token);
	}
}
