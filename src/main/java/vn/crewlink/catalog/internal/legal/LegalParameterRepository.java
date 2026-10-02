package vn.crewlink.catalog.internal.legal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface LegalParameterRepository extends JpaRepository<LegalParameterVersion, UUID> {
	Optional<LegalParameterVersion> findByTenantIdAndCodeAndRegionCodeAndBracketFromAndEffectiveToIsNull(
			UUID tenantId, LegalParameterCode code, String regionCode, BigDecimal bracketFrom);
	List<LegalParameterVersion> findByTenantIdOrderByCodeAscEffectiveFromDesc(UUID tenantId);
}
