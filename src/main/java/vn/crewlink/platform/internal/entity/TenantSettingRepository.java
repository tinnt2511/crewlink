package vn.crewlink.platform.internal.entity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TenantSettingRepository extends JpaRepository<TenantSetting, UUID> {

	Optional<TenantSetting> findByTenantIdAndSettingKey(UUID tenantId, String settingKey);

	List<TenantSetting> findAllByTenantId(UUID tenantId);
}
