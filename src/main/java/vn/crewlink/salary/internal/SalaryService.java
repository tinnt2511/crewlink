package vn.crewlink.salary.internal;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.salary.SalaryPermissions;
import vn.crewlink.salary.SalaryQuery;
import vn.crewlink.salary.SalaryRecordView;

@Service
class SalaryService {
	private final SalaryRecordRepository records;
	private final DataScopeService scopes;
	private final JdbcTemplate jdbc;
	private final AuditTrail audit;
	private final SalaryQuery query;
	SalaryService(SalaryRecordRepository records, DataScopeService scopes, JdbcTemplate jdbc, AuditTrail audit, SalaryQuery query) {
		this.records = records; this.scopes = scopes; this.jdbc = jdbc; this.audit = audit; this.query = query;
	}
	@Transactional(readOnly = true)
	List<SalaryRecordView> history(UUID tenantId, UUID employeeId) {
		java.time.LocalDate today = java.time.LocalDate.now();
		if (!scopes.canAccess(SalaryPermissions.SALARY_READ, tenantId, employeeId, today, today))
			throw new org.springframework.security.access.AccessDeniedException("Không được xem lương của nhân viên");
		requireEmployee(tenantId, employeeId);
		return records.findByTenantIdAndEmployeeIdOrderByEffectiveFromDesc(tenantId, employeeId).stream().map(this::view).toList();
	}
	/** Mức lương đang hiệu lực hôm nay của mọi nhân viên trong công ty (nhân viên chưa có hồ sơ lương không có dòng). */
	@Transactional(readOnly = true)
	List<SalaryRecordView> current(UUID tenantId) {
		java.time.LocalDate today = java.time.LocalDate.now();
		var visible = scopes.visible(SalaryPermissions.SALARY_READ, tenantId, today, today);
		return query.effectiveAt(tenantId, today).stream().filter(r -> visible.contains(r.employeeId())).toList();
	}
	@Transactional
	SalaryRecordView add(UUID tenantId, UUID employeeId, SalaryController.SalaryRequest request) {
		scopes.requireCompany(SalaryPermissions.SALARY_WRITE, tenantId);
		requireEmployee(tenantId, employeeId);
		records.findByTenantIdAndEmployeeIdAndEffectiveToIsNull(tenantId, employeeId).ifPresent(current -> {
			if (!request.effectiveFrom().isAfter(current.getEffectiveFrom()))
				throw new IllegalArgumentException("Ngày hiệu lực mới phải sau bản ghi hiện tại");
			current.closeAt(request.effectiveFrom()); records.saveAndFlush(current);
		});
		SalaryRecord saved = records.save(new SalaryRecord(tenantId, employeeId, request.baseSalary(), request.allowance(),
				request.currency(), request.effectiveFrom(), request.reason()));
		audit.record(tenantId, AuditEntityTypes.SALARY_RECORD, saved.getId(), AuditActions.CREATED, java.util.Set.of("baseSalary", "allowance", "currency", "effectiveFrom", "reason"));
		return view(saved);
	}
	private void requireEmployee(UUID tenantId, UUID employeeId) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM employees WHERE id = ? AND tenant_id = ?", Integer.class, employeeId, tenantId);
		if (count == null || count != 1) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
	}
	private SalaryRecordView view(SalaryRecord r) { return new SalaryRecordView(r.getId(), r.getTenantId(), r.getEmployeeId(), r.getBaseSalary(), r.getAllowance(), r.getCurrency(), r.getEffectiveFrom(), r.getEffectiveTo(), r.getReason()); }
}
