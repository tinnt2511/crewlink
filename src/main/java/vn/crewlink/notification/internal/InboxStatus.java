package vn.crewlink.notification.internal;

enum InboxStatus {
	ALL,
	UNREAD,
	READ;

	static InboxStatus from(String raw) {
		if (raw == null || raw.isBlank()) {
			return ALL;
		}
		try {
			return InboxStatus.valueOf(raw.trim().toUpperCase());
		} catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("status phải là ALL, UNREAD hoặc READ");
		}
	}
}
