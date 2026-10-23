package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.leave.LeaveQuery;
import vn.crewlink.roster.RosterQuery;

class PositionCandidateServiceTest {
	private final UUID tenant = UUID.randomUUID(), pos = UUID.randomUUID(), weld = UUID.randomUUID(), safety = UUID.randomUUID();
	private final UUID best = UUID.randomUUID(), ok = UUID.randomUUID(), weak = UUID.randomUUID(), holder = UUID.randomUUID(), away = UUID.randomUUID(), gone = UUID.randomUUID();
	private final LocalDate day = LocalDate.of(2026, 10, 23);
	private final RosterQuery roster = mock(RosterQuery.class);
	private final EmployeeQuery employees = mock(EmployeeQuery.class);
	private final LeaveQuery leaves = mock(LeaveQuery.class);
	private final PositionCandidateService service = new PositionCandidateService(roster, employees, leaves, mock(DataScopeService.class));

	private EmployeeQuery.Summary person(UUID id, String code, LocalDate hired) { return new EmployeeQuery.Summary(id, tenant, code, "Người " + code, hired, "ACTIVE"); }

	private void given(List<RosterQuery.PositionRequirement> required) {
		when(employees.position(pos)).thenReturn(Optional.of(new EmployeeQuery.PositionInfo(pos, tenant, UUID.randomUUID(), "Tổ trưởng hàn")));
		when(roster.positionRequirements(tenant, pos)).thenReturn(required);
		when(roster.skillLevels(tenant)).thenReturn(Map.of(best, Map.of(weld, 5, safety, 4), ok, Map.of(weld, 3, safety, 3), weak, Map.of(weld, 2, safety, 5),
				holder, Map.of(weld, 5, safety, 5), away, Map.of(weld, 4, safety, 4), gone, Map.of(weld, 5, safety, 5)));
		when(employees.positionHolders(pos, day)).thenReturn(Set.of(holder));
		when(employees.activeSummaries(tenant)).thenReturn(List.of(person(best, "B", day.minusYears(1)), person(ok, "O", day.minusYears(3)), person(weak, "W", null), person(holder, "H", null), person(away, "A", null)));
		when(leaves.approved(any(), any(), any(), any())).thenReturn(List.of(new LeaveQuery.Approved(away, "ANNUAL", day, day.plusDays(3), null)));
	}

	@Test
	void ranksQualifiedActiveNonHolderNotOnLeaveBySurplus() {
		given(List.of(new RosterQuery.PositionRequirement(weld, "HAN", "Hàn", 3), new RosterQuery.PositionRequirement(safety, "AT", "An toàn", 3)));
		var result = service.candidates(tenant, pos, day, 14, 10);
		assertThat(result.requirementsConfigured()).isTrue();
		assertThat(result.candidates()).extracting(PositionCandidateService.Candidate::employeeId).containsExactly(best, ok);
		assertThat(result.candidates().getFirst().surplus()).isEqualTo(3);
	}

	@Test
	void returnsNothingWhenPositionHasNoRequirements() {
		given(List.of());
		var result = service.candidates(tenant, pos, day, 14, 10);
		assertThat(result.requirementsConfigured()).isFalse();
		assertThat(result.candidates()).isEmpty();
	}

	@Test
	void respectsLimit() {
		given(List.of(new RosterQuery.PositionRequirement(weld, "HAN", "Hàn", 3)));
		assertThat(service.candidates(tenant, pos, day, 14, 1).candidates()).hasSize(1);
	}
}
