package vn.crewlink.roster.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SkillRepository extends JpaRepository<Skill, UUID> {
	Optional<Skill> findByIdAndTenantId(UUID id, UUID tenantId);
	List<Skill> findByTenantIdOrderByCode(UUID tenantId);
	List<Skill> findByTenantIdAndIdIn(UUID tenantId, java.util.Collection<UUID> ids);
}
interface ProductionLineRepository extends JpaRepository<ProductionLine, UUID> {
	Optional<ProductionLine> findByIdAndTenantId(UUID id, UUID tenantId);
	List<ProductionLine> findByTenantIdOrderByCode(UUID tenantId);
}
interface EmployeeSkillProfileRepository extends JpaRepository<EmployeeSkillProfile, UUID> {
	Optional<EmployeeSkillProfile> findByEmployeeId(UUID employeeId);
}
interface RosterSlotRepository extends JpaRepository<RosterSlot, UUID> {
	Optional<RosterSlot> findByIdAndTenantId(UUID id, UUID tenantId);
	List<RosterSlot> findByTenantIdAndWorkDateBetweenOrderByStartAt(UUID tenantId, java.time.LocalDate from, java.time.LocalDate to);
}
interface SwapWantRepository extends JpaRepository<SwapWant, UUID> {
	Optional<SwapWant> findByIdAndTenantId(UUID id, UUID tenantId);
	boolean existsByEmployeeIdAndSlotId(UUID employeeId, UUID slotId);
}
