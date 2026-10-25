package vn.crewlink.post.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Tag tạo ngầm khi gắn vào post/blog; tên đầu tiên được dùng làm tên hiển thị cho slug đó. */
@Component
class TagService {
	static final int MAX_PER_ITEM = 10;
	static final int MAX_SEARCH = 20;

	private final TagRepository tags;
	private final ContentMapper mapper;
	TagService(TagRepository tags, ContentMapper mapper) { this.tags = tags; this.mapper = mapper; }

	/** Gộp tên trùng theo slug ("An toàn", "an toan" là một), giữ thứ tự client gửi. */
	List<Tag> resolve(UUID tenantId, List<String> names) {
		if (names == null || names.isEmpty()) return List.of();
		Map<String, String> bySlug = new LinkedHashMap<>();
		for (String raw : names) {
			String name = raw.strip().replaceAll("\\s+", " ");
			String slug = Slugs.of(name, Tag.MAX_SLUG_LENGTH);
			if (slug.isEmpty()) throw new IllegalArgumentException("Tag phải có chữ hoặc số: " + raw);
			bySlug.putIfAbsent(slug, name);
		}
		Map<String, Tag> existing = tags.findByTenantIdAndSlugIn(tenantId, bySlug.keySet()).stream()
				.collect(Collectors.toMap(Tag::getSlug, Function.identity()));
		List<Tag> result = new ArrayList<>(bySlug.size());
		bySlug.forEach((slug, name) -> result.add(existing.containsKey(slug) ? existing.get(slug) : tags.save(new Tag(tenantId, name, slug))));
		return result;
	}

	Map<UUID, TagView> views(Collection<UUID> tagIds) {
		if (tagIds.isEmpty()) return Map.of();
		return tags.findByIdIn(tagIds).stream().collect(Collectors.toMap(Tag::getId, mapper::toView));
	}

	List<TagView> search(UUID tenantId, String query, Integer limit) {
		String prefix = query == null ? "" : Slugs.of(query, Tag.MAX_SLUG_LENGTH);
		return tags.search(tenantId, prefix, ContentSupport.pageSize(limit, MAX_SEARCH)).stream().map(mapper::toView).toList();
	}

	/** Bộ lọc theo tag nhận cả tên lẫn slug; chuẩn hoá về slug giống lúc lưu. */
	static String filterSlug(String tag) {
		String value = ContentSupport.trimToNull(tag);
		return value == null ? null : Slugs.of(value, Tag.MAX_SLUG_LENGTH);
	}
}
