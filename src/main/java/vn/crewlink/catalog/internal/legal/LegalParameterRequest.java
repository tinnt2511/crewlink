package vn.crewlink.catalog.internal.legal;

import java.math.BigDecimal;
import java.time.LocalDate;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record LegalParameterRequest(@NotNull LegalParameterCode code,
		@Size(max = 30) String regionCode,
		BigDecimal bracketFrom, BigDecimal bracketTo,
		@NotNull @DecimalMin("0") BigDecimal value, @NotNull LegalParameterUnit unit,
		@NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
		@NotBlank @Size(max = 255) String legalReference,
		@NotBlank @Size(max = 1000) @Pattern(regexp = "https://.+") String sourceUrl) {}
