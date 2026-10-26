package vn.crewlink.graph.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Phần thuần tính toán của phát hiện chấm hộ, tách khỏi Neo4j để kiểm thử không cần CSDL: gom cặp đồng chấm, tìm cụm liên thông
 * (Weakly Connected Components trên đồ thị CO_PUNCH) và chấm điểm rủi ro = kích thước cụm × tần suất.
 * Louvain của GDS không dùng vì Neo4j Community không có GDS; với đồ thị đồng chấm đã lọc theo ngưỡng, cụm liên thông là đủ để giao HR xem.
 */
final class FraudAnalyzer {
	static final int MAX_SAMPLES = 5;
	private FraudAnalyzer() {}

	/** Hai lần chấm của hai nhân viên cùng một thiết bị cách nhau dưới ngưỡng (thời điểm là epoch millis). */
	record CoPunch(String a, String b, String device, long tsA, long tsB, String punchA, String punchB) {}
	record SharedDevice(String device, List<String> employees, long punches, long firstTs, long lastTs) {
		double risk() { return (double) employees.size() * punches; }
	}
	/** {@code a < b} theo thứ tự chuỗi; {@code count} là số cặp lần chấm khác nhau, không phải số dòng truy vấn. */
	record Pair(String a, String b, int count, long firstTs, long lastTs, Set<String> devices, List<CoPunch> samples) {
		double risk() { return 2.0 * count; }
	}
	record Cluster(List<String> members, int coPunches, double risk, List<Pair> pairs) {}

	/** Gom theo cặp nhân viên, mỗi cặp lần chấm (punchA, punchB) chỉ tính một lần dù truy vấn trả trùng. */
	static List<Pair> pairs(List<CoPunch> rows) {
		Map<String, Map<String, CoPunch>> byPair = new TreeMap<>();
		for (CoPunch r : rows) {
			String a = r.a().compareTo(r.b()) <= 0 ? r.a() : r.b(), b = r.a().compareTo(r.b()) <= 0 ? r.b() : r.a();
			byPair.computeIfAbsent(a + "|" + b, k -> new LinkedHashMap<>()).putIfAbsent(r.punchA() + "|" + r.punchB(), r);
		}
		List<Pair> out = new ArrayList<>();
		byPair.forEach((key, events) -> {
			String[] ids = key.split("\\|");
			List<CoPunch> sorted = events.values().stream().sorted(Comparator.comparingLong(c -> Math.min(c.tsA(), c.tsB()))).toList();
			Set<String> devices = new TreeSet<>();
			sorted.forEach(c -> devices.add(c.device()));
			out.add(new Pair(ids[0], ids[1], sorted.size(), Math.min(sorted.getFirst().tsA(), sorted.getFirst().tsB()),
					Math.max(sorted.getLast().tsA(), sorted.getLast().tsB()), devices, sorted.subList(0, Math.min(MAX_SAMPLES, sorted.size()))));
		});
		out.sort(Comparator.comparingInt(Pair::count).reversed().thenComparing(Pair::a).thenComparing(Pair::b));
		return out;
	}

	/** Cặp đạt ngưỡng ({@code count >= minCount}). */
	static List<Pair> suspectPairs(List<Pair> pairs, int minCount) { return pairs.stream().filter(p -> p.count() >= minCount).toList(); }

	/** Cụm liên thông từ các cặp đã lọc; chỉ trả cụm từ 3 người trở lên vì cụm 2 người chính là cặp. */
	static List<Cluster> clusters(List<Pair> suspectPairs) {
		Map<String, String> parent = new HashMap<>();
		for (Pair p : suspectPairs) union(parent, p.a(), p.b());
		Map<String, List<Pair>> byRoot = new TreeMap<>();
		for (Pair p : suspectPairs) byRoot.computeIfAbsent(find(parent, p.a()), k -> new ArrayList<>()).add(p);
		List<Cluster> out = new ArrayList<>();
		for (List<Pair> group : byRoot.values()) {
			Set<String> members = new TreeSet<>();
			group.forEach(p -> { members.add(p.a()); members.add(p.b()); });
			if (members.size() < 3) continue;
			int total = group.stream().mapToInt(Pair::count).sum();
			out.add(new Cluster(List.copyOf(members), total, (double) members.size() * total, group));
		}
		out.sort(Comparator.comparingDouble(Cluster::risk).reversed());
		return out;
	}

	private static String find(Map<String, String> parent, String x) {
		parent.putIfAbsent(x, x);
		String root = x;
		while (!parent.get(root).equals(root)) root = parent.get(root);
		while (!parent.get(x).equals(root)) { String next = parent.get(x); parent.put(x, root); x = next; }
		return root;
	}
	private static void union(Map<String, String> parent, String a, String b) { parent.put(find(parent, a), find(parent, b)); }

	/** Bằng chứng một cặp lần chấm: thiết bị, hai thời điểm, độ lệch giây. */
	static Map<String, Object> sample(CoPunch c) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("device", c.device()); m.put("employeeA", c.a()); m.put("employeeB", c.b());
		m.put("tsA", c.tsA()); m.put("tsB", c.tsB()); m.put("gapSeconds", Math.abs(c.tsA() - c.tsB()) / 1000);
		return m;
	}
	static Set<String> idsOf(List<Pair> pairs) {
		Set<String> ids = new LinkedHashSet<>();
		pairs.forEach(p -> { ids.add(p.a()); ids.add(p.b()); });
		return ids;
	}
}
