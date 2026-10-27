package vn.crewlink.post.internal;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Tổng hợp cảm xúc cho cả trang trong hai truy vấn, dùng chung cho post và blog. */
@Component
class ReactionStats {
	private final ContentReactionRepository reactions;
	ReactionStats(ContentReactionRepository reactions) { this.reactions = reactions; }

	/** {@code totals}: counter phi chuẩn hoá đọc từ posts/blogs, không đếm lại. */
	Map<UUID, ReactionSummary> summaries(TargetType type, UUID me, Map<UUID, Integer> totals) {
		Map<UUID, ReactionSummary> result = new HashMap<>();
		if (totals.isEmpty()) return result;
		Collection<UUID> ids = totals.keySet();
		Map<UUID, Map<ReactionType, Long>> byType = new HashMap<>();
		for (Object[] row : reactions.countByType(type, ids)) {
			byType.computeIfAbsent((UUID) row[0], k -> new EnumMap<>(ReactionType.class))
					.put((ReactionType) row[1], ((Number) row[2]).longValue());
		}
		Map<UUID, ReactionType> mine = new HashMap<>();
		// Người đọc công khai không đăng nhập (me null) thì không có cảm xúc của mình.
		if (me != null) {
			for (ContentReaction reaction : reactions.mine(type, me, ids)) mine.put(reaction.getTargetId(), reaction.getReactionType());
		}
		totals.forEach((id, total) -> result.put(id, new ReactionSummary(total,
				byType.getOrDefault(id, Map.of()), mine.get(id))));
		return result;
	}

	/** Ngay sau khi đổi cảm xúc counter trong entity đã cũ, nên tổng lấy từ số đếm theo loại vừa truy vấn. */
	ReactionSummary fresh(TargetType type, UUID me, UUID targetId) {
		ReactionSummary summary = summaries(type, me, Map.of(targetId, 0)).get(targetId);
		long total = summary.byType().values().stream().mapToLong(Long::longValue).sum();
		return new ReactionSummary(total, summary.byType(), summary.myReaction());
	}
}
