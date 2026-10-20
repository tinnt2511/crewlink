package vn.crewlink.graph.internal;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Cache Redis cho phạm vi dữ liệu theo (tenant, quản lý, khoảng ngày). Vô hiệu hóa theo tenant bằng số phiên bản
 * ({@code INCR}) nằm trong khóa nên không cần quét/xóa từng khóa; khóa cũ tự hết hạn theo TTL. TTL ngắn (mặc định 10 giây)
 * là lưới an toàn: nếu Redis lỗi đúng lúc vô hiệu hóa, dữ liệu cũ vẫn không sống quá TTL. Redis lỗi thì bỏ qua cache (degrade),
 * không bao giờ làm hỏng truy vấn.
 */
@Component
class ScopeCache {
	private static final Logger log = LoggerFactory.getLogger(ScopeCache.class);
	private final StringRedisTemplate redis;
	private final Duration ttl;
	ScopeCache(StringRedisTemplate redis, @Value("${crewlink.graph.scope-cache-ttl:PT10S}") Duration ttl) { this.redis = redis; this.ttl = ttl; }

	Optional<Set<UUID>> get(UUID tenantId, UUID manager, LocalDate from, LocalDate to) {
		try {
			String value = redis.opsForValue().get(key(tenantId, manager, from, to));
			if (value == null) return Optional.empty();
			return Optional.of(value.isEmpty() ? Set.of() : Arrays.stream(value.split(",")).map(UUID::fromString).collect(Collectors.toSet()));
		}
		catch (RuntimeException ex) {
			log.warn("Không đọc được cache phạm vi từ Redis: {}", ex.getMessage());
			return Optional.empty();
		}
	}

	void put(UUID tenantId, UUID manager, LocalDate from, LocalDate to, Set<UUID> ids) {
		try {
			redis.opsForValue().set(key(tenantId, manager, from, to), ids.stream().map(UUID::toString).collect(Collectors.joining(",")), ttl);
		}
		catch (RuntimeException ex) {
			log.warn("Không ghi được cache phạm vi vào Redis: {}", ex.getMessage());
		}
	}

	/** Gọi sau khi projector đã ghi xong Neo4j (trước đó, request đọc có thể nạp lại dữ liệu cũ vào cache). */
	void invalidate(UUID tenantId) {
		try {
			redis.opsForValue().increment(versionKey(tenantId));
		}
		catch (RuntimeException ex) {
			log.warn("Không vô hiệu hóa được cache phạm vi (sẽ hết hạn sau {}): {}", ttl, ex.getMessage());
		}
	}

	private String key(UUID tenantId, UUID manager, LocalDate from, LocalDate to) {
		String version = redis.opsForValue().get(versionKey(tenantId));
		return "graph:scope:" + tenantId + ":v" + (version == null ? "0" : version) + ":" + manager + ":" + from + ":" + to;
	}
	private static String versionKey(UUID tenantId) { return "graph:scope:ver:" + tenantId; }
}
