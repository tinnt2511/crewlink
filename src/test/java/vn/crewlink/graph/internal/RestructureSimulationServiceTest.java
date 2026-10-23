package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;

class RestructureSimulationServiceTest {
	private final UUID tenant = UUID.randomUUID();
	private final UUID root = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), a1 = UUID.randomUUID();
	private final UUID headRoot = UUID.randomUUID(), headA = UUID.randomUUID(), headB = UUID.randomUUID();
	private final Neo4jReader neo4j = mock(Neo4jReader.class);
	private final EmployeeQuery employees = mock(EmployeeQuery.class);
	private final RestructureSimulationService service = new RestructureSimulationService(neo4j, mock(DataScopeService.class), employees);
	private final LocalDate day = LocalDate.of(2026, 10, 23);

	private static Record row(Map<String, String> values) {
		Record r = mock(Record.class);
		values.forEach((k, v) -> { Value value = mock(Value.class); when(value.asString()).thenReturn(v); when(value.asString(any())).thenReturn(v); when(r.get(k)).thenReturn(value); });
		return r;
	}

	private void tree() {
		// root ─ a ─ a1 ; root ─ b ; trưởng: root=headRoot, a=headA, b=headB
		List<Record> units = List.of(row(Map.of("id", root.toString(), "name", "Gốc")), row(Map.of("id", a.toString(), "name", "A")), row(Map.of("id", b.toString(), "name", "B")), row(Map.of("id", a1.toString(), "name", "A1")));
		List<Record> parents = List.of(row(Map.of("parentId", root.toString(), "childId", a.toString())), row(Map.of("parentId", root.toString(), "childId", b.toString())), row(Map.of("parentId", a.toString(), "childId", a1.toString())));
		List<Record> heads = List.of(row(Map.of("unitId", root.toString(), "headId", headRoot.toString())), row(Map.of("unitId", a.toString(), "headId", headA.toString())), row(Map.of("unitId", b.toString(), "headId", headB.toString())));
		List<Record> members = List.of(row(Map.of("unitId", a1.toString(), "employeeId", UUID.randomUUID().toString())), row(Map.of("unitId", a.toString(), "employeeId", UUID.randomUUID().toString())));
		List<EmployeeQuery.Summary> people = List.of(
				new EmployeeQuery.Summary(headRoot, tenant, "R", "Trưởng gốc", null, "ACTIVE"), new EmployeeQuery.Summary(headA, tenant, "A", "Trưởng A", null, "ACTIVE"), new EmployeeQuery.Summary(headB, tenant, "B", "Trưởng B", null, "ACTIVE"));
		when(neo4j.read(argThat(q -> q != null && q.contains("o.name AS name")), any())).thenReturn(units);
		when(neo4j.read(argThat(q -> q != null && q.contains("PARENT_OF")), any())).thenReturn(parents);
		when(neo4j.read(argThat(q -> q != null && q.contains("MANAGES")), any())).thenReturn(heads);
		when(neo4j.read(argThat(q -> q != null && q.contains("ASSIGNED_TO")), any())).thenReturn(members);
		when(employees.summaries(any())).thenReturn(people);
	}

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
