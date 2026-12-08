package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;

class RestructureSimulationServiceTest {
	private final UUID tenant = UUID.randomUUID();
	private final UUID root = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), a1 = UUID.randomUUID();
	private final UUID headRoot = UUID.randomUUID(), headA = UUID.randomUUID(), headB = UUID.randomUUID();
	private final OrgTreeData tree = mock(OrgTreeData.class);
	private final EmployeeQuery employees = mock(EmployeeQuery.class);
	private final RestructureSimulationService service = new RestructureSimulationService(tree, mock(DataScopeService.class), employees);
	private final LocalDate day = LocalDate.of(2026, 10, 23);

	private void tree() {
		// root ─ a ─ a1 ; root ─ b ; trưởng: root=headRoot, a=headA, b=headB
		var units = List.of(unit(root, "Gốc"), unit(a, "A"), unit(b, "B"), unit(a1, "A1"));
		var parents = List.of(pair(root, a), pair(root, b), pair(a, a1));
		var heads = List.of(pair(root, headRoot), pair(a, headA), pair(b, headB));
		var members = List.of(pair(a1, UUID.randomUUID()), pair(a, UUID.randomUUID()));
		List<EmployeeQuery.Summary> people = List.of(
				new EmployeeQuery.Summary(headRoot, tenant, "R", "Trưởng gốc", null, "ACTIVE"), new EmployeeQuery.Summary(headA, tenant, "A", "Trưởng A", null, "ACTIVE"), new EmployeeQuery.Summary(headB, tenant, "B", "Trưởng B", null, "ACTIVE"));
		when(tree.units(any(), any())).thenReturn(units);
		when(tree.parents(any(), any())).thenReturn(parents);
		when(tree.heads(any(), any())).thenReturn(heads);
		when(tree.members(any(), any())).thenReturn(members);
		when(employees.summaries(any())).thenReturn(people);
	}

	private static OrgTreeData.Unit unit(UUID id, String name) { return new OrgTreeData.Unit(id.toString(), null, name); }
	private static OrgTreeData.Pair pair(UUID a, UUID b) { return new OrgTreeData.Pair(a.toString(), b.toString()); }

	@Test
	void movingUnderSiblingSwapsOnlyTheDifferingAncestorHeads() {
		tree();
		var sim = service.moveUnit(tenant, a1, b, day);
		assertThat(sim.movedUnits()).isEqualTo(1);
		assertThat(sim.movedEmployees()).isEqualTo(1);
		assertThat(sim.losing()).extracting(c -> c.managerEmployeeId()).containsExactly(headA);
		assertThat(sim.gaining()).extracting(c -> c.managerEmployeeId()).containsExactly(headB);
	}

	@Test
	void movingWholeBranchCountsSubtree() {
		tree();
		var sim = service.moveUnit(tenant, a, b, day);
		assertThat(sim.movedUnits()).isEqualTo(2);
		assertThat(sim.movedEmployees()).isEqualTo(2);
		assertThat(sim.losing()).isEmpty();
		assertThat(sim.gaining()).extracting(c -> c.managerEmployeeId()).containsExactly(headB);
	}

	@Test
	void rejectsMovingIntoOwnSubtree() {
		tree();
		assertThatThrownBy(() -> service.moveUnit(tenant, a, a1, day)).isInstanceOf(IllegalArgumentException.class);
	}
}
