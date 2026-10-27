package vn.crewlink.post.internal;

import java.text.Normalizer;
import java.util.Locale;

/** Slug ASCII cho URL blog/tag: bỏ dấu tiếng Việt (kể cả đ), chỉ giữ a-z, 0-9 và gạch nối. */
final class Slugs {

	private Slugs() {
	}

	static String of(String text, int maxLength) {
		String plain = Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
				.replaceAll("\\p{M}", "");
		String slug = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
		if (slug.length() > maxLength) {
			slug = slug.substring(0, maxLength).replaceAll("-+$", "");
		}
		return slug;
	}
}
