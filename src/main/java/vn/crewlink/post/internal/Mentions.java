package vn.crewlink.post.internal;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ADR-003: mention trong post viết dạng {@code @[user_id]}. Lưu id thay vì tên để đổi tên không làm hỏng bài cũ;
 * client tự thay bằng tên lấy từ {@code mentions} trong PostView.
 */
final class Mentions {

	static final int MAX_PER_POST = 20;
	private static final Pattern MENTION = Pattern.compile("@\\[([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})]");

	private Mentions() {
	}

	static Set<UUID> parse(String content) {
		Set<UUID> result = new LinkedHashSet<>();
		Matcher matcher = MENTION.matcher(content);
		while (matcher.find()) {
			result.add(UUID.fromString(matcher.group(1)));
		}
		if (result.size() > MAX_PER_POST) {
			throw new IllegalArgumentException("Mỗi bài nhắc tối đa " + MAX_PER_POST + " người");
		}
		return result;
	}
}
