package vn.crewlink.catalog.internal.legal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.catalog.CatalogPermissions;
import vn.crewlink.catalog.LegalParameterQuery;
import vn.crewlink.catalog.LegalParameterView;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.platform.BusinessConflictException;

@Service
class LegalParameterService {
	private final LegalParameterRepository versions;
	private final LegalParameterMapper mapper;
	private final LegalParameterQuery query;
	private final DataScopeService scopes;
	LegalParameterService(LegalParameterRepository versions, LegalParameterMapper mapper,
			LegalParameterQuery query, DataScopeService scopes) {
		this.versions = versions; this.mapper = mapper; this.query = query; this.scopes = scopes;
	}
	@Transactional(readOnly = true)
	List<LegalParameterView> at(UUID tenantId, LocalDate date) {
		scopes.requireCompany(CatalogPermissions.LEGAL_PARAMETER_READ, tenantId);
		return query.at(tenantId, date);
	}
	@Transactional(readOnly = true)
	List<LegalParameterView> history(UUID tenantId) {
		scopes.requireCompany(CatalogPermissions.LEGAL_PARAMETER_READ, tenantId);
		return versions.findByTenantIdOrderByCodeAscEffectiveFromDesc(tenantId).stream().map(mapper::toView).toList();
	}
	@Transactional
	LegalParameterView create(UUID tenantId, LegalParameterRequest request) {
		scopes.requireCompany(CatalogPermissions.LEGAL_PARAMETER_WRITE, tenantId);
		validate(request);
		String region = request.regionCode() == null ? "" : request.regionCode().trim();
		BigDecimal bracket = request.bracketFrom() == null ? BigDecimal.valueOf(-1) : request.bracketFrom();
		versions.findByTenantIdAndCodeAndRegionCodeAndBracketFromAndEffectiveToIsNull(
				tenantId, request.code(), region, bracket).ifPresent(previous -> {
			if (!request.effectiveFrom().isAfter(previous.getEffectiveFrom()))
				throw new BusinessConflictException("Ngày hiệu lực phải sau phiên bản đang mở");
			previous.closeAt(request.effectiveFrom());
			// Exclusion constraint cần thấy bản cũ đã đóng trước khi insert bản mới.
			versions.saveAndFlush(previous);
		});
		return mapper.toView(versions.save(new LegalParameterVersion(tenantId, request)));
	}
	private void validate(LegalParameterRequest request) {
		if (request.effectiveTo() != null && !request.effectiveTo().isAfter(request.effectiveFrom()))
			throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
		boolean tax = request.code() == LegalParameterCode.PERSONAL_INCOME_TAX_BRACKET;
		boolean wage = request.code() == LegalParameterCode.REGIONAL_MINIMUM_WAGE;
		if (tax != (request.bracketFrom() != null)
				|| wage != (request.regionCode() != null && !request.regionCode().isBlank())
				|| (!tax && request.bracketTo() != null))
			throw new IllegalArgumentException("Vùng hoặc bậc thuế không phù hợp loại tham số");
		if (tax && (request.bracketFrom().signum() < 0
				|| (request.bracketTo() != null && request.bracketTo().compareTo(request.bracketFrom()) <= 0)))
			throw new IllegalArgumentException("Khoảng bậc thuế không hợp lệ");
		if (wage != (request.unit() == LegalParameterUnit.VND))
			throw new IllegalArgumentException("Đơn vị tham số không hợp lệ");
		if (request.unit() == LegalParameterUnit.PERCENT && request.value().compareTo(BigDecimal.valueOf(100)) > 0)
			throw new IllegalArgumentException("Tỷ lệ không được vượt 100%");
	}
}
