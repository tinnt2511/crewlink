package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class ScopeServiceTest {
	private final UUID tenant = UUID.randomUUID(), manager = UUID.randomUUID();
	private final LocalDate day = LocalDate.of(2026, 10, 20);

	@Test void rejectsInvalidRangesBeforeTouchingTheDatabase() {
		JdbcClient jdbc = mock(JdbcClient.class);
		var service = new ScopeService(jdbc);
		assertThatThrownBy(() -> service.employeesManagedBy(tenant, manager, day, day.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.employeesManagedBy(tenant, manager, day, day.plusDays(400))).isInstanceOf(IllegalArgumentException.class);
		verify(jdbc, never()).sql(any(String.class));
	}
}
