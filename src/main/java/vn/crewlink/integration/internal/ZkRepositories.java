package vn.crewlink.integration.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface ZkDeviceRepository extends JpaRepository<ZkDevice, UUID> {
	Optional<ZkDevice> findBySerialNumber(String serialNumber);
	Optional<ZkDevice> findByIdAndTenantId(UUID id, UUID tenantId);
	List<ZkDevice> findByTenantIdOrderByName(UUID tenantId);
}
interface ZkPinRepository extends JpaRepository<ZkPin, UUID> {
	Optional<ZkPin> findByTenantIdAndPin(UUID tenantId, String pin);
	List<ZkPin> findByTenantIdOrderByPin(UUID tenantId);
	void deleteByTenantIdAndPin(UUID tenantId, String pin);
}
interface ZkEventRepository extends JpaRepository<ZkEvent, UUID> {
	boolean existsByDeviceIdAndPinAndOccurredAt(UUID deviceId, String pin, Instant occurredAt);
	List<ZkEvent> findByTenantIdAndOccurredAtBetweenOrderByOccurredAtDesc(UUID tenantId, Instant from, Instant to, Pageable page);
	List<ZkEvent> findByTenantIdAndResultAndOccurredAtBetweenOrderByOccurredAtDesc(UUID tenantId, String result, Instant from, Instant to, Pageable page);
	List<ZkEvent> findByTenantIdAndResultOrderByOccurredAt(UUID tenantId, String result, Pageable page);
}
