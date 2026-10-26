package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.crewlink.graph.internal.FraudAnalyzer.CoPunch;

class FraudAnalyzerTest {
	private int seq;

	private CoPunch co(String a, String b, String device, long ts, long gapMs) {
		seq++;
		return new CoPunch(a, b, device, ts, ts + gapMs, "pa" + seq, "pb" + seq);
	}

	@Test
	void countsDistinctPunchPairsOnceEvenWhenRowsRepeat() {
		CoPunch one = co("a", "b", "d1", 1_000, 5_000);
		var pairs = FraudAnalyzer.pairs(List.of(one, one, co("a", "b", "d1", 100_000, 2_000)));
		assertThat(pairs).hasSize(1);
		assertThat(pairs.getFirst().count()).isEqualTo(2);
		assertThat(pairs.getFirst().firstTs()).isEqualTo(1_000);
		assertThat(pairs.getFirst().lastTs()).isEqualTo(102_000);
	}

	@Test
	void normalizesPairOrderSoReversedRowsMerge() {
		var pairs = FraudAnalyzer.pairs(List.of(co("a", "b", "d1", 0, 1_000), co("b", "a", "d1", 500_000, 1_000)));
		assertThat(pairs).hasSize(1);
		assertThat(pairs.getFirst().a()).isEqualTo("a");
		assertThat(pairs.getFirst().count()).isEqualTo(2);
	}

	@Test
	void suspectPairsNeedAtLeastMinCount() {
		List<CoPunch> rows = new ArrayList<>();
		for (int i = 0; i < 3; i++) rows.add(co("a", "b", "d1", i * 100_000L, 1_000));
		for (int i = 0; i < 2; i++) rows.add(co("c", "d", "d2", i * 100_000L, 1_000));
		var suspects = FraudAnalyzer.suspectPairs(FraudAnalyzer.pairs(rows), 3);
		assertThat(suspects).extracting(FraudAnalyzer.Pair::a).containsExactly("a");
		assertThat(suspects.getFirst().risk()).isEqualTo(6.0);
	}

	@Test
	void clustersChainOfPairsAndIgnoresTwoPersonComponents() {
		List<CoPunch> rows = new ArrayList<>();
		// a-b, b-c, c-d tạo một cụm 4 người; x-y chỉ là một cặp.
		for (String[] p : new String[][] {{"a", "b"}, {"b", "c"}, {"c", "d"}, {"x", "y"}})
			for (int i = 0; i < 3; i++) rows.add(co(p[0], p[1], "dev-" + p[0], i * 100_000L, 1_000));
		var clusters = FraudAnalyzer.clusters(FraudAnalyzer.suspectPairs(FraudAnalyzer.pairs(rows), 3));
		assertThat(clusters).hasSize(1);
		assertThat(clusters.getFirst().members()).containsExactly("a", "b", "c", "d");
		assertThat(clusters.getFirst().coPunches()).isEqualTo(9);
		assertThat(clusters.getFirst().risk()).isEqualTo(36.0); // 4 người × 9 lần
	}

	@Test
	void sampleExplainsDeviceTimesAndGap() {
		var sample = FraudAnalyzer.sample(co("a", "b", "dev-1", 10_000, 25_000));
		assertThat(sample).containsEntry("device", "dev-1").containsEntry("gapSeconds", 25L).containsEntry("tsA", 10_000L).containsEntry("tsB", 35_000L);
	}
}
