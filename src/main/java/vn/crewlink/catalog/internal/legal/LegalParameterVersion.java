package vn.crewlink.catalog.internal.legal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "legal_parameter_versions")
class LegalParameterVersion extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 80)
	private LegalParameterCode code;
	@Column(name = "region_code", nullable = false, updatable = false, length = 30)
	private String regionCode;
	@Column(name = "bracket_from", nullable = false, updatable = false, precision = 18, scale = 2)
	private BigDecimal bracketFrom;
	@Column(name = "bracket_to", updatable = false, precision = 18, scale = 2)
	private BigDecimal bracketTo;
	@Column(nullable = false, updatable = false, precision = 18, scale = 4)
	private BigDecimal value;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private LegalParameterUnit unit;
	@Column(name = "effective_from", nullable = false, updatable = false)
	private LocalDate effectiveFrom;
	@Column(name = "effective_to")
	private LocalDate effectiveTo;
	@Column(name = "legal_reference", nullable = false, updatable = false)
	private String legalReference;
	@Column(name = "source_url", nullable = false, updatable = false, length = 1000)
	private String sourceUrl;

	protected LegalParameterVersion() {}
	LegalParameterVersion(UUID tenantId, LegalParameterRequest request) {
		this.tenantId = tenantId; code = request.code(); regionCode = request.regionCode() == null ? "" : request.regionCode().trim();
		bracketFrom = request.bracketFrom() == null ? BigDecimal.valueOf(-1) : request.bracketFrom();
		bracketTo = request.bracketTo(); value = request.value(); unit = request.unit();
		effectiveFrom = request.effectiveFrom(); effectiveTo = request.effectiveTo();
		legalReference = request.legalReference().trim(); sourceUrl = request.sourceUrl().trim();
	}
	void closeAt(LocalDate date) { effectiveTo = date; }
	public UUID getTenantId() { return tenantId; }
	public LegalParameterCode getCode() { return code; }
	public String getRegionCode() { return regionCode; }
	public BigDecimal getBracketFrom() { return bracketFrom; }
	public BigDecimal getBracketTo() { return bracketTo; }
	public BigDecimal getValue() { return value; }
	public LegalParameterUnit getUnit() { return unit; }
	public LocalDate getEffectiveFrom() { return effectiveFrom; }
	public LocalDate getEffectiveTo() { return effectiveTo; }
	public String getLegalReference() { return legalReference; }
	public String getSourceUrl() { return sourceUrl; }
}
