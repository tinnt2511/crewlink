package vn.crewlink.platform.internal.entity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserSettingRepository extends JpaRepository<UserSetting, UUID> {

	Optional<UserSetting> findByUserIdAndSettingKey(UUID userId, String settingKey);

	List<UserSetting> findAllByUserId(UUID userId);
}
