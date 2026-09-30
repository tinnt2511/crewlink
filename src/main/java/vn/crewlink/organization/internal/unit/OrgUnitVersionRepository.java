package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface OrgUnitVersionRepository extends JpaRepository<OrgUnitVersion, UUID> {

	Optional<OrgUnitVersion> findByOrgUnitIdAndEffectiveToIsNull(UUID orgUnitId);

	List<OrgUnitVersion> findByOrgUnitIdOrderByEffectiveFromDesc(UUID orgUnitId);

	List<OrgUnitVersion> findByOrgUnitIdInAndEffectiveToIsNull(Collection<UUID> orgUnitIds);

	@Query("""
			SELECT v FROM OrgUnitVersion v
			WHERE v.orgUnitId IN :orgUnitIds
			  AND v.effectiveFrom <= :atDate
			  AND (v.effectiveTo IS NULL OR v.effectiveTo > :atDate)
			""")
	List<OrgUnitVersion> findActiveAtDate(Collection<UUID> orgUnitIds, LocalDate atDate);
}
