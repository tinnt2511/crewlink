package vn.crewlink.roster;

import java.util.List;
import java.util.UUID;

/** Graph-backed validation contract for a persisted roster swap cycle. */
public interface SwapCycleValidation {
	Result validate(UUID tenantId, List<Step> steps);

	record Step(UUID employeeId, UUID givesSlotId, UUID receivesSlotId) {}
	record Result(boolean valid, List<String> reasons) {}
}
