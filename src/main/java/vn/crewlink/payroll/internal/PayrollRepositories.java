package vn.crewlink.payroll.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface PayComponentRepository extends JpaRepository<PayComponent, UUID> {
	List<PayComponent> findByTenantIdOrderBySortOrderAscCodeAsc(UUID tenantId);
	Optional<PayComponent> findByIdAndTenantId(UUID id, UUID tenantId);
	boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
interface PayComponentVersionRepository extends JpaRepository<PayComponentVersion, UUID> {
	List<PayComponentVersion> findByTenantIdOrderByComponentIdAscVersionDesc(UUID tenantId);
	List<PayComponentVersion> findByComponentIdOrderByVersionDesc(UUID componentId);
}
interface PayrollRunRepository extends JpaRepository<PayrollRun, UUID> {
	Optional<PayrollRun> findByIdAndTenantId(UUID id, UUID tenantId);
	Optional<PayrollRun> findByTenantIdAndYearAndMonth(UUID tenantId, int year, int month);
	List<PayrollRun> findByTenantIdOrderByYearDescMonthDesc(UUID tenantId);
}
interface PayslipRepository extends JpaRepository<Payslip, UUID> {
	List<Payslip> findByRunId(UUID runId);
	Optional<Payslip> findByRunIdAndEmployeeId(UUID runId, UUID employeeId);
	boolean existsByRunIdAndStatus(UUID runId, String status);
	@Modifying @Query("delete from Payslip p where p.runId = :runId")
	void deleteByRunId(UUID runId);
}
interface PayslipLineRepository extends JpaRepository<PayslipLine, UUID> {
	List<PayslipLine> findByPayslipIdOrderBySortOrder(UUID payslipId);
	@Modifying @Query("delete from PayslipLine l where l.payslipId in (select p.id from Payslip p where p.runId = :runId)")
	void deleteByRunId(UUID runId);
	List<PayslipLine> findByPayslipIdIn(Collection<UUID> payslipIds);
}
