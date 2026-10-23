package vn.crewlink.roster.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SwapCycleServiceTest {
	@Test
	void acceptsDirectTwoPersonCycle() {
		UUID a = UUID.randomUUID(), b = UUID.randomUUID(), s1 = UUID.randomUUID(), s2 = UUID.randomUUID();
		assertThatCode(() -> SwapCycleService.validateShape(List.of(
				new SwapCycleStepRequest(a, s1, s2), new SwapCycleStepRequest(b, s2, s1)))).doesNotThrowAnyException();
	}

	@Test
	void rejectsNonClosedCycle() {
		UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
		UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID(), s3 = UUID.randomUUID();
		assertThatThrownBy(() -> SwapCycleService.validateShape(List.of(
				new SwapCycleStepRequest(a, s1, s2), new SwapCycleStepRequest(b, s2, s3),
				new SwapCycleStepRequest(c, s3, UUID.randomUUID()))))
			.isInstanceOfAny(IllegalArgumentException.class, RuntimeException.class);
	}
}
