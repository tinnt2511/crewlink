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
import vn.crewlink.catalog.LegalParameterQuery;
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
	private final LegalParameterQuery legal;
	SalaryService(SalaryRecordRepository records, DataScopeService scopes, JdbcTemplate jdbc, AuditTrail audit, SalaryQuery query,
			LegalParameterQuery legal) {
		this.records = records; this.scopes = scopes; this.jdbc = jdbc; this.audit = audit; this.query = query; this.legal = legal;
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
		requireAboveMinimumWage(tenantId, request);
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
	/** Lương cơ bản không được thấp hơn mức lương tối thiểu vùng thấp nhất công ty đã nhập; chưa nhập thì không kiểm tra. */
	private void requireAboveMinimumWage(UUID tenantId, SalaryController.SalaryRequest request) {
		if (!"VND".equals(request.currency())) return;
		legal.at(tenantId, request.effectiveFrom()).stream()
				.filter(p -> "REGIONAL_MINIMUM_WAGE".equals(p.code()) && "VND".equals(p.unit()))
				.map(vn.crewlink.catalog.LegalParameterView::value).min(java.util.Comparator.naturalOrder())
				.ifPresent(min -> {
					if (request.baseSalary().compareTo(min) < 0)
						throw new IllegalArgumentException("Lương cơ bản thấp hơn mức lương tối thiểu vùng thấp nhất (" + min.toBigInteger() + " VND)");
				});
	}
	/**
	 * Hủy bản ghi lương nhập sai: chỉ bản mới nhất của nhân viên và chỉ khi chưa có kỳ lương nào tính từ ngày hiệu lực của nó
	 * (kỳ lương đã tính dùng bản ghi này). Bản ngay trước được mở lại để mức lương liên tục.
	 */
	@Transactional
	void cancel(UUID tenantId, UUID employeeId, UUID recordId) {
		scopes.requireCompany(SalaryPermissions.SALARY_WRITE, tenantId);
		requireEmployee(tenantId, employeeId);
		List<SalaryRecord> all = records.findByTenantIdAndEmployeeIdOrderByEffectiveFromDesc(tenantId, employeeId);
		SalaryRecord target = all.stream().filter(r -> r.getId().equals(recordId)).findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy bản ghi lương"));
		if (!all.getFirst().getId().equals(recordId))
			throw new vn.crewlink.platform.BusinessConflictException("Chỉ hủy được bản ghi lương mới nhất của nhân viên");
		Integer runs = jdbc.queryForObject("SELECT count(*) FROM payroll_runs WHERE tenant_id = ? AND make_date(year, month, 1) + interval '1 month' > ?",
				Integer.class, tenantId, java.sql.Date.valueOf(target.getEffectiveFrom()));
		if (runs != null && runs > 0)
			throw new vn.crewlink.platform.BusinessConflictException("Đã có kỳ lương tính từ ngày hiệu lực của bản ghi này nên không hủy được; hãy thêm bản ghi mới");
		// Xóa phải được ghi trước khi mở lại bản cũ, nếu không ràng buộc khoảng hiệu lực thấy hai bản chồng nhau.
		records.delete(target);
		records.flush();
		if (all.size() > 1) { all.get(1).reopen(); records.save(all.get(1)); }
		audit.record(tenantId, AuditEntityTypes.SALARY_RECORD, recordId, AuditActions.DELETED, java.util.Set.of("baseSalary", "effectiveFrom"));
	}
	private void requireEmployee(UUID tenantId, UUID employeeId) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM employees WHERE id = ? AND tenant_id = ?", Integer.class, employeeId, tenantId);
		if (count == null || count != 1) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
	}
	private SalaryRecordView view(SalaryRecord r) { return new SalaryRecordView(r.getId(), r.getTenantId(), r.getEmployeeId(), r.getBaseSalary(), r.getAllowance(), r.getCurrency(), r.getEffectiveFrom(), r.getEffectiveTo(), r.getReason()); }
}
