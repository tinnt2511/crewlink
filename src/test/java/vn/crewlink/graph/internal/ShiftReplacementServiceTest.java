package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.springframework.http.HttpStatus;
import vn.crewlink.graph.GraphUnavailableException;

class ShiftReplacementServiceTest {
	private static final long H = 3600;
	// Ô ca 8h, hai ngày liên tiếp 08:00–16:00 (giây epoch tương đối).
	private static final ShiftReplacementService.Slot DAY1 = new ShiftReplacementService.Slot(8 * H, 16 * H, 8, "2026-11-10", Map.of("S", 2));
	private static final ShiftReplacementService.Slot DAY2 = new ShiftReplacementService.Slot(32 * H, 40 * H, 8, "2026-11-11", Map.of("S", 2));

	private static ShiftReplacementService.Person person(int level, double ot, List<String> rosterIds, List<long[]> roster) {
		return new ShiftReplacementService.Person(Map.of("S", level), roster, rosterIds, Map.of("otHours_2026_11", ot));
	}

	@Test void feasibleSwapPassesAllConstraints() {
		var people = Map.of("a", person(3, 0, List.of("s1"), List.<long[]>of(new long[] {8 * H, 16 * H})),
				"b", person(2, 0, List.of("s2"), List.<long[]>of(new long[] {32 * H, 40 * H})));
		assertThat(ShiftReplacementService.feasible(List.of("a", "b"), List.of("s1", "s2"), Map.of("s1", DAY1, "s2", DAY2), people, 40, 12 * H)).isTrue();
	}

	@Test void missingRequiredSkillLevelRejectsChain() {
		var people = Map.of("a", person(1, 0, List.of("s1"), List.<long[]>of(new long[] {8 * H, 16 * H})),
				"b", person(2, 0, List.of("s2"), List.<long[]>of(new long[] {32 * H, 40 * H})));
		assertThat(ShiftReplacementService.feasible(List.of("a", "b"), List.of("s1", "s2"), Map.of("s1", DAY1, "s2", DAY2), people, 40, 12 * H)).isFalse();
	}

	@Test void restGapAgainstOtherRosteredSlotRejectsChain() {
		// a còn ca khác 22:00 ngày 1 → 06:00 ngày 2, nghỉ chỉ 2h trước ca nhận lúc 08:00 ngày 2.
		var a = person(3, 0, List.of("s1", "x"), List.of(new long[] {8 * H, 16 * H}, new long[] {22 * H, 30 * H}));
		var b = person(2, 0, List.of("s2"), List.<long[]>of(new long[] {32 * H, 40 * H}));
		assertThat(ShiftReplacementService.feasible(List.of("a", "b"), List.of("s1", "s2"), Map.of("s1", DAY1, "s2", DAY2), Map.of("a", a, "b", b), 40, 12 * H)).isFalse();
	}

	@Test void overtimeCeilingRejectsChainOnlyWhenReceivedSlotIsLonger() {
		var longer = new ShiftReplacementService.Slot(32 * H, 44 * H, 12, "2026-11-11", Map.of("S", 2));
		var people = Map.of("a", person(3, 30, List.of("s1"), List.<long[]>of(new long[] {8 * H, 16 * H})),
				"b", person(3, 0, List.of("s2"), List.<long[]>of(new long[] {32 * H, 44 * H})));
		// a đã 30h OT, nhận ca 12h trả ca 8h → +4h = 34h ≤ 40h: hợp lệ; trần 33h thì vượt.
		assertThat(ShiftReplacementService.feasible(List.of("a", "b"), List.of("s1", "s2"), Map.of("s1", DAY1, "s2", longer), people, 40, 12 * H)).isTrue();
		assertThat(ShiftReplacementService.feasible(List.of("a", "b"), List.of("s1", "s2"), Map.of("s1", DAY1, "s2", longer), people, 33, 12 * H)).isFalse();
	}

	@Test void betweennessOfBridgeSkillIsHighest() {
		// e1 - bridge - e2 và e2 - other: bridge nằm trên đường đi giữa hai nửa đồ thị.
		var scores = SkillRiskService.betweenness(List.of(new String[] {"e1", "bridge"}, new String[] {"e2", "bridge"}, new String[] {"e2", "other"}));
		assertThat(scores.get("bridge")).isGreaterThan(scores.get("other"));
		assertThat(scores.get("e2")).isGreaterThan(scores.get("e1"));
	}

	@Test void unavailableNeo4jMapsToGraphUnavailable() {
		Driver driver = mock(Driver.class);
		when(driver.session()).thenThrow(new ServiceUnavailableException("down"));
		assertThatThrownBy(() -> new Neo4jReader(driver).read("RETURN 1", Map.of())).isInstanceOf(GraphUnavailableException.class);
		var problem = new GraphExceptionHandler().handleUnavailable(new GraphUnavailableException("x", null));
		assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
	}
}
