package vn.crewlink.platform.internal.cache;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Quản lý Cache-Aside trên Redis cho Settings để giảm tải truy vấn cơ sở dữ liệu.
 */
@Component
public class SettingCacheManager {

	private static final Logger log = LoggerFactory.getLogger(SettingCacheManager.class);
	private static final Duration CACHE_TTL = Duration.ofHours(24);

	private final StringRedisTemplate redisTemplate;

	public SettingCacheManager(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	public Optional<String> getTenantSetting(UUID tenantId, String key) {
		try {
			String redisKey = "setting:tenant:" + tenantId + ":" + key;
			String val = redisTemplate.opsForValue().get(redisKey);
			return Optional.ofNullable(val);
		}
		catch (Exception e) {
			log.warn("Failed to get tenant setting from Redis cache: {}", e.getMessage());
			return Optional.empty();
		}
	}

	public void putTenantSetting(UUID tenantId, String key, String value) {
		try {
			String redisKey = "setting:tenant:" + tenantId + ":" + key;
			redisTemplate.opsForValue().set(redisKey, value, CACHE_TTL);
		}
		catch (Exception e) {
			log.warn("Failed to put tenant setting to Redis cache: {}", e.getMessage());
		}
	}

	public void evictTenantSetting(UUID tenantId, String key) {
		try {
			String redisKey = "setting:tenant:" + tenantId + ":" + key;
			redisTemplate.delete(redisKey);
		}
		catch (Exception e) {
			log.warn("Failed to evict tenant setting from Redis cache: {}", e.getMessage());
		}
	}

	public Optional<String> getUserSetting(UUID userId, String key) {
		try {
			String redisKey = "setting:user:" + userId + ":" + key;
			String val = redisTemplate.opsForValue().get(redisKey);
			return Optional.ofNullable(val);
		}
		catch (Exception e) {
			log.warn("Failed to get user setting from Redis cache: {}", e.getMessage());
			return Optional.empty();
		}
	}

	public void putUserSetting(UUID userId, String key, String value) {
		try {
			String redisKey = "setting:user:" + userId + ":" + key;
			redisTemplate.opsForValue().set(redisKey, value, CACHE_TTL);
		}
		catch (Exception e) {
			log.warn("Failed to put user setting to Redis cache: {}", e.getMessage());
		}
	}

	public void evictUserSetting(UUID userId, String key) {
		try {
			String redisKey = "setting:user:" + userId + ":" + key;
			redisTemplate.delete(redisKey);
		}
		catch (Exception e) {
			log.warn("Failed to evict user setting from Redis cache: {}", e.getMessage());
		}
	}
}
