package vn.crewlink.graph.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.roster.SwapCycleValidation;

@Component
class GraphSwapCycleValidation implements SwapCycleValidation {
	private final ShiftReplacementService replacements;
	GraphSwapCycleValidation(ShiftReplacementService replacements) { this.replacements = replacements; }
	@Override public Result validate(UUID tenantId, List<Step> steps) {
		try { return replacements.validate(tenantId, steps); }
		catch (vn.crewlink.graph.GraphUnavailableException ex) { throw new vn.crewlink.roster.SwapCycleValidationUnavailableException(ex.getMessage(), ex); }
	}
}
