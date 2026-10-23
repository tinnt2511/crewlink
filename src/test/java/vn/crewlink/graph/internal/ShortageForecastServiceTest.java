package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.leave.LeaveQuery;
import vn.crewlink.roster.RosterQuery;

class ShortageForecastServiceTest {
	private final UUID tenant = UUID.randomUUID(), line = UUID.randomUUID(), slot = UUID.randomUUID();
	private final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
	private final LocalDate day = LocalDate.of(2026, 10, 28);
	private final RosterQuery roster = mock(RosterQuery.class);
	private final LeaveQuery leaves = mock(LeaveQuery.class);
	private final EmployeeQuery employees = mock(EmployeeQuery.class);
	private final ShortageForecastService service = new ShortageForecastService(roster, leaves, employees, mock(DataScopeService.class));

	private EmployeeQuery.Summary person(UUID id, String code, String status) { return new EmployeeQuery.Summary(id, tenant, code, "Người " + code, null, status); }

	private void givenSlot(int min, Set<UUID> members) {
		when(roster.staffing(eq(tenant), any(), any())).thenReturn(List.of(new RosterQuery.SlotStaffing(slot, line, "Hàn", day, Instant.now(), Instant.now().plusSeconds(3600), min, members)));
		when(employees.summaries(any())).thenReturn(List.of(person(a, "A", "ACTIVE"), person(b, "B", "ACTIVE"), person(c, "C", "DISABLED")));
	}

	@Test
	void reportsShortageWhenMemberOnApprovedLeave() {
		givenSlot(2, Set.of(a, b));
		when(leaves.approved(eq(tenant), any(), any(), any())).thenReturn(List.of(new LeaveQuery.Approved(a, "ANNUAL", day.minusDays(1), day.plusDays(1), null)));
		var result = service.forecast(tenant, day, day);
		assertThat(result).hasSize(1);
		assertThat(result.getFirst().missing()).isEqualTo(1);
		assertThat(result.getFirst().absent()).extracting(ShortageForecastService.Absent::reason).containsExactly("ON_LEAVE");
	}

	@Test
	void ignoresNonAbsenceLeaveKindsAndFullSlots() {
		givenSlot(2, Set.of(a, b));
		when(leaves.approved(eq(tenant), any(), any(), any())).thenReturn(List.of(new LeaveQuery.Approved(a, "LATE", day, day, 30)));
		assertThat(service.forecast(tenant, day, day)).isEmpty();
	}

	@Test
	void countsInactiveMemberAsMissing() {
		givenSlot(2, Set.of(a, c));
		when(leaves.approved(eq(tenant), any(), any(), any())).thenReturn(List.of());
		var result = service.forecast(tenant, day, day);
		assertThat(result).hasSize(1);
		assertThat(result.getFirst().absent()).extracting(ShortageForecastService.Absent::reason).containsExactly("INACTIVE");
	}

	@Test
	void rejectsRangeOverSixtyThreeDays() {
		assertThatThrownBy(() -> service.forecast(tenant, day, day.plusDays(63))).isInstanceOf(IllegalArgumentException.class);
	}
}
