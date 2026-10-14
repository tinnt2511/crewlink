package vn.crewlink.payroll.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FormulaTest {
	private static Formula.Context ctx(Map<String, String> values) {
		return new Formula.Context() {
			public BigDecimal variable(String name) {
				if (!values.containsKey(name)) throw new Formula.FormulaException("Thiếu biến " + name);
				return new BigDecimal(values.get(name));
			}
			public BigDecimal progressiveTax(BigDecimal taxable) { return taxable.multiply(new BigDecimal("0.1")); }
		};
	}
	private static BigDecimal eval(String source, Map<String, String> values) {
		return Formula.parse(source).evaluate(ctx(values));
	}

	@Test
	void respectsPrecedenceAndParentheses() {
		assertThat(eval("2 + 3 * 4", Map.of())).isEqualByComparingTo("14");
		assertThat(eval("(2 + 3) * 4", Map.of())).isEqualByComparingTo("20");
		assertThat(eval("-2 * -3 - 1", Map.of())).isEqualByComparingTo("5");
		assertThat(eval("10 - 4 - 3", Map.of())).isEqualByComparingTo("3");
	}

	@Test
	void timeBasedSalaryWithOvertimeUsesDecimalArithmetic() {
		// Lương = CB / công chuẩn × công thực tế + CB / (công chuẩn × 8) × giờ OT × hệ số
		Map<String, String> v = Map.of("luong_cb", "10400000", "cong_chuan", "26", "cong_thuc_te", "25",
				"gio_ot", "5", "he_so_ot", "1.5");
		assertThat(eval("luong_cb / cong_chuan * cong_thuc_te + luong_cb / (cong_chuan * 8) * gio_ot * he_so_ot", v))
				.isEqualByComparingTo("10375000");
		assertThat(eval("0.1 + 0.2", Map.of())).isEqualByComparingTo("0.3");
	}

	@Test
	void functionsAndConditions() {
		assertThat(eval("IF(x >= 100, 5, 7)", Map.of("x", "100"))).isEqualByComparingTo("5");
		assertThat(eval("if(x < 100, 5, 7)", Map.of("x", "100"))).isEqualByComparingTo("7");
		assertThat(eval("MIN(3, 9, 2) + MAX(1, 4)", Map.of())).isEqualByComparingTo("6");
		assertThat(eval("ROUND(2.345, 2)", Map.of())).isEqualByComparingTo("2.35");
		assertThat(eval("FLOOR(2.9) + CEIL(2.1) + ABS(-1)", Map.of())).isEqualByComparingTo("6");
		assertThat(eval("a != b", Map.of("a", "1", "b", "2"))).isEqualByComparingTo("1");
		assertThat(eval("THUE_LUY_TIEN(1000)", Map.of())).isEqualByComparingTo("100");
	}

	@Test
	void collectsReferencedVariablesButNotFunctions() {
		assertThat(Formula.parse("MAX(a, b * c) + a").variables()).containsExactlyInAnyOrder("a", "b", "c");
	}

	@Test
	void rejectsMalformedAndUnsafeInput() {
		for (String bad : new String[] { "", "  ", "1 +", "(1 + 2", "1 2", "foo(1)", "IF(1, 2)", "1 / 0 +", "System.exit(0)",
				"a = 1", "1 & 2", "\"x\"", "ROUND()" })
			assertThatThrownBy(() -> eval(bad, Map.of("a", "1"))).as(bad).isInstanceOf(Formula.FormulaException.class);
		assertThatThrownBy(() -> eval("1 / 0", Map.of())).hasMessageContaining("Chia cho 0");
		assertThatThrownBy(() -> Formula.parse("(".repeat(100) + "1" + ")".repeat(100))).hasMessageContaining("lồng");
		assertThatThrownBy(() -> Formula.parse("1+".repeat(1500) + "1")).hasMessageContaining("quá dài");
	}

	@Test
	void ordersComponentsByDependencyAndRejectsCycles() {
		Map<String, Set<String>> deps = new LinkedHashMap<>();
		deps.put("net", Set.of("gross", "bhxh"));
		deps.put("gross", Set.of("luong_cb"));
		deps.put("bhxh", Set.of("gross"));
		assertThat(Formula.topologicalOrder(deps)).containsExactly("gross", "bhxh", "net");
		deps.put("gross", Set.of("net"));
		assertThatThrownBy(() -> Formula.topologicalOrder(deps)).hasMessageContaining("vòng");
	}
}
