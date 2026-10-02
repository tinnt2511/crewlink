package vn.crewlink.catalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Phiên bản tham số đã được quản trị viên nhập cùng căn cứ pháp lý. */
public record LegalParameterView(UUID id, UUID tenantId, String code, String regionCode,
		BigDecimal bracketFrom, BigDecimal bracketTo, BigDecimal value, String unit,
		LocalDate effectiveFrom, LocalDate effectiveTo, String legalReference, String sourceUrl) {}
