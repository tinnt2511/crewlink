package vn.crewlink.post.internal;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.UserDirectory;

/** Tra tác giả theo lô cho cả trang thay vì từng bài một; dùng chung cho post, blog và bình luận. */
@Component
class Authors {
	private final UserDirectory users;
	private final ContentMapper mapper;
	Authors(UserDirectory users, ContentMapper mapper) { this.users = users; this.mapper = mapper; }

	Map<UUID, AuthorView> of(Collection<UUID> userIds) {
		Map<UUID, UserDirectory.Profile> profiles = users.profiles(userIds);
		Map<UUID, AuthorView> result = new HashMap<>();
		for (UUID id : userIds) {
			UserDirectory.Profile profile = profiles.get(id);
			result.put(id, profile == null ? AuthorView.unknown(id) : mapper.toView(profile));
		}
		return result;
	}

	AuthorView of(UUID userId) {
		return of(java.util.Set.of(userId)).get(userId);
	}
}

final class ContentSupport {
	static final int DEFAULT_PAGE_SIZE = 20;

	private ContentSupport() {
	}

	/**
	 * Postgres chỉ giữ tới micro giây còn Instant.now() có thể chi tiết hơn (100 ns trên Windows): cắt trước khi lưu
	 * để giá trị trả về trong response trùng với giá trị client đọc lại sau đó.
	 */
	static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

	static int pageSize(Integer limit, int max) {
		return limit == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(limit, max));
	}

	/** Chuỗi tuỳ chọn: cắt khoảng trắng, rỗng coi như không có. */
	static String trimToNull(String value) {
		if (value == null) return null;
		String stripped = value.strip();
		return stripped.isEmpty() ? null : stripped;
	}
}
