package vn.crewlink.attendance.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface FraudSuspectRepository extends JpaRepository<FraudSuspect, UUID> {
	Optional<FraudSuspect> findByTenantIdAndKindAndSubjectKey(UUID tenantId, String kind, String subjectKey);
	Optional<FraudSuspect> findByIdAndTenantId(UUID id, UUID tenantId);
	List<FraudSuspect> findByTenantIdOrderByRiskScoreDescDetectedAtDesc(UUID tenantId);
	List<FraudSuspect> findByTenantIdAndStatusOrderByRiskScoreDescDetectedAtDesc(UUID tenantId, String status);
}
