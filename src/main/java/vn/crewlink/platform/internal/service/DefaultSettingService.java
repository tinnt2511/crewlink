package vn.crewlink.platform.internal.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingRegistry;
import vn.crewlink.platform.SettingResponse;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingService;
import vn.crewlink.platform.internal.cache.SettingCacheManager;
import vn.crewlink.platform.internal.entity.TenantSetting;
import vn.crewlink.platform.internal.entity.TenantSettingRepository;
import vn.crewlink.platform.internal.entity.UserSetting;
import vn.crewlink.platform.internal.entity.UserSettingRepository;

@Service
public class DefaultSettingService implements SettingService {

	private static final Logger log = LoggerFactory.getLogger(DefaultSettingService.class);

	private final TenantSettingRepository tenantSettingRepository;
	private final UserSettingRepository userSettingRepository;
	private final SettingCacheManager cacheManager;
	private final SettingRegistry registry;

	public DefaultSettingService(
			TenantSettingRepository tenantSettingRepository,
			UserSettingRepository userSettingRepository,
			SettingCacheManager cacheManager, SettingRegistry registry
	) {
		this.tenantSettingRepository = tenantSettingRepository;
		this.userSettingRepository = userSettingRepository;
		this.cacheManager = cacheManager;
		this.registry = registry;
	}

	@Override
	@Transactional(readOnly = true)
	public <T> T get(UUID tenantId, UUID userId, SettingKey<T> key) {
		// 1. Kiểm tra User Preference (nếu có userId)
		if (userId != null) {
			Optional<String> cachedUserVal = cacheManager.getUserSetting(userId, key.code());
			if (cachedUserVal.isPresent()) {
				return key.parse(cachedUserVal.get());
			}

			Optional<UserSetting> userSetting = userSettingRepository.findByUserIdAndSettingKey(userId, key.code());
			if (userSetting.isPresent()) {
				cacheManager.putUserSetting(userId, key.code(), userSetting.get().getSettingValue());
				return key.parse(userSetting.get().getSettingValue());
			}
		}

		// 2. Kiểm tra Tenant Setting (nếu có tenantId)
		if (tenantId != null) {
			return getTenantSetting(tenantId, key);
		}

		// 3. Fallback về System Default
		return key.defaultValue();
	}

	@Override
	@Transactional(readOnly = true)
	public <T> T getTenantSetting(UUID tenantId, SettingKey<T> key) {
		if (tenantId == null) {
			return key.defaultValue();
		}

		Optional<String> cachedTenantVal = cacheManager.getTenantSetting(tenantId, key.code());
		if (cachedTenantVal.isPresent()) {
			return key.parse(cachedTenantVal.get());
		}

		Optional<TenantSetting> tenantSetting = tenantSettingRepository.findByTenantIdAndSettingKey(tenantId, key.code());
		if (tenantSetting.isPresent()) {
			cacheManager.putTenantSetting(tenantId, key.code(), tenantSetting.get().getSettingValue());
			return key.parse(tenantSetting.get().getSettingValue());
		}

		return key.defaultValue();
	}

	@Override
	@Transactional
	public <T> void setTenantSetting(UUID tenantId, SettingKey<T> key, T value) {
		String strValue = String.valueOf(key.coerce(value));
		TenantSetting setting = tenantSettingRepository.findByTenantIdAndSettingKey(tenantId, key.code())
				.orElseGet(() -> new TenantSetting(tenantId, key.code(), strValue, key.settingType()));

		setting.setSettingValue(strValue);
		tenantSettingRepository.save(setting);
		cacheManager.putTenantSetting(tenantId, key.code(), strValue);

		log.info("Updated Tenant setting [{}] for tenant [{}] = [{}]", key.code(), tenantId, strValue);
	}

	@Override
	@Transactional
	public <T> void setUserSetting(UUID userId, SettingKey<T> key, T value) {
		String strValue = String.valueOf(key.coerce(value));
		UserSetting setting = userSettingRepository.findByUserIdAndSettingKey(userId, key.code())
				.orElseGet(() -> new UserSetting(userId, key.code(), strValue, key.settingType()));

		setting.setSettingValue(strValue);
		userSettingRepository.save(setting);
		cacheManager.putUserSetting(userId, key.code(), strValue);

		log.info("Updated User setting [{}] for user [{}] = [{}]", key.code(), userId, strValue);
	}

	@Override
	@Transactional(readOnly = true)
	public List<SettingResponse> getUserPreferences(UUID tenantId, UUID userId) {
		List<SettingResponse> responses = new ArrayList<>();

		// Lấy danh sách các User Setting chuẩn
		List<SettingKey<?>> userKeys = registry.definitions().stream()
				.filter(key -> key.scope() == SettingScope.USER).toList();

		for (SettingKey<?> key : userKeys) {
			Object value = get(tenantId, userId, key);
			SettingScope resolvedFrom = SettingScope.SYSTEM;

			if (userId != null && userSettingRepository.findByUserIdAndSettingKey(userId, key.code()).isPresent()) {
				resolvedFrom = SettingScope.USER;
			}
			else if (tenantId != null && tenantSettingRepository.findByTenantIdAndSettingKey(tenantId, key.code()).isPresent()) {
				resolvedFrom = SettingScope.TENANT;
			}

			responses.add(new SettingResponse(key.code(), value, key.settingType(), resolvedFrom, key.description()));
		}

		return responses;
	}

	@Override
	@Transactional(readOnly = true)
	public List<SettingResponse> getTenantSettings(UUID tenantId) {
		List<SettingResponse> responses = new ArrayList<>();

		List<SettingKey<?>> tenantKeys = registry.definitions().stream()
				.filter(key -> key.scope() == SettingScope.TENANT).toList();

		for (SettingKey<?> key : tenantKeys) {
			Object value = getTenantSetting(tenantId, key);
			SettingScope resolvedFrom = tenantSettingRepository.findByTenantIdAndSettingKey(tenantId, key.code()).isPresent()
					? SettingScope.TENANT
					: SettingScope.SYSTEM;

			responses.add(new SettingResponse(key.code(), value, key.settingType(), resolvedFrom, key.description()));
		}

		return responses;
	}
}
