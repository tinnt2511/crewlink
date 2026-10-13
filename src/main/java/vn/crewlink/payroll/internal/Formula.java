package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * DSL biểu thức lương (ADR-04): chỉ có số, biến, toán tử số học/so sánh và một tập hàm cố định.
 * Không có cách gọi code tùy ý — parser tự viết thay vì nhúng script engine để khách hàng
 * tự cấu hình công thức mà không mở bề mặt thực thi mã. Mọi phép tính dùng BigDecimal.
 */
final class Formula {
	/** Cung cấp giá trị biến và các hàm phụ thuộc dữ liệu pháp lý khi đánh giá. */
	interface Context {
		BigDecimal variable(String name);
		BigDecimal progressiveTax(BigDecimal taxable);
	}
	static final class FormulaException extends IllegalArgumentException {
		FormulaException(String message) { super(message); }
	}
	private static final MathContext MC = new MathContext(28, RoundingMode.HALF_UP);
	private static final int MAX_LENGTH = 2000;
	private static final int MAX_DEPTH = 40;
	private static final Set<String> FUNCTIONS = Set.of("MIN", "MAX", "ROUND", "FLOOR", "CEIL", "ABS", "IF", "THUE_LUY_TIEN");

	private final Node root;
	private final Set<String> variables;

	private Formula(Node root, Set<String> variables) { this.root = root; this.variables = variables; }

	static Formula parse(String source) {
		if (source == null || source.isBlank()) throw new FormulaException("Công thức trống");
		if (source.length() > MAX_LENGTH) throw new FormulaException("Công thức quá dài");
		Parser parser = new Parser(source);
		Node node = parser.expression(0);
		parser.expectEnd();
		return new Formula(node, parser.variables);
	}
	/** Tên biến công thức tham chiếu; dùng để dựng đồ thị phụ thuộc và phát hiện vòng lặp. */
	Set<String> variables() { return variables; }
	BigDecimal evaluate(Context context) { return root.eval(context); }

	private sealed interface Node permits Num, Var, Neg, Bin, Call {
		BigDecimal eval(Context ctx);
	}
	private record Num(BigDecimal value) implements Node {
		public BigDecimal eval(Context ctx) { return value; }
	}
	private record Var(String name) implements Node {
		public BigDecimal eval(Context ctx) { return ctx.variable(name); }
	}
	private record Neg(Node inner) implements Node {
		public BigDecimal eval(Context ctx) { return inner.eval(ctx).negate(); }
	}
	private record Bin(char op, Node left, Node right) implements Node {
		public BigDecimal eval(Context ctx) {
			BigDecimal a = left.eval(ctx), b = right.eval(ctx);
			return switch (op) {
				case '+' -> a.add(b, MC);
				case '-' -> a.subtract(b, MC);
				case '*' -> a.multiply(b, MC);
				case '/' -> {
					if (b.signum() == 0) throw new FormulaException("Chia cho 0");
					yield a.divide(b, MC);
				}
				// So sánh trả 1/0 để dùng làm điều kiện của IF mà không cần kiểu boolean riêng.
				case '<' -> bool(a.compareTo(b) < 0);
				case '>' -> bool(a.compareTo(b) > 0);
				case 'l' -> bool(a.compareTo(b) <= 0);
				case 'g' -> bool(a.compareTo(b) >= 0);
				case '=' -> bool(a.compareTo(b) == 0);
				case '!' -> bool(a.compareTo(b) != 0);
				default -> throw new FormulaException("Toán tử không hỗ trợ: " + op);
			};
		}
		private static BigDecimal bool(boolean value) { return value ? BigDecimal.ONE : BigDecimal.ZERO; }
	}
	private record Call(String name, List<Node> args) implements Node {
		public BigDecimal eval(Context ctx) {
			return switch (name) {
				case "IF" -> args.get(0).eval(ctx).signum() != 0 ? args.get(1).eval(ctx) : args.get(2).eval(ctx);
				case "MIN" -> fold(ctx, BigDecimal::min);
				case "MAX" -> fold(ctx, BigDecimal::max);
				case "ABS" -> args.get(0).eval(ctx).abs();
				case "FLOOR" -> args.get(0).eval(ctx).setScale(0, RoundingMode.FLOOR);
				case "CEIL" -> args.get(0).eval(ctx).setScale(0, RoundingMode.CEILING);
				case "ROUND" -> {
					int scale = args.size() == 2 ? args.get(1).eval(ctx).intValueExact() : 0;
					yield args.get(0).eval(ctx).setScale(scale, RoundingMode.HALF_UP);
				}
				case "THUE_LUY_TIEN" -> ctx.progressiveTax(args.get(0).eval(ctx));
				default -> throw new FormulaException("Hàm không hỗ trợ: " + name);
			};
		}
		private BigDecimal fold(Context ctx, java.util.function.BinaryOperator<BigDecimal> op) {
			BigDecimal result = args.get(0).eval(ctx);
			for (int i = 1; i < args.size(); i++) result = op.apply(result, args.get(i).eval(ctx));
			return result;
		}
	}

	private static final class Parser {
		private final String text;
		private int pos;
		private int depth;
		private final Set<String> variables = new LinkedHashSet<>();
		Parser(String text) { this.text = text; }

		// Độ ưu tiên: so sánh (1) < cộng/trừ (2) < nhân/chia (3) < dấu âm (4).
		Node expression(int minPrecedence) {
			if (++depth > MAX_DEPTH) throw new FormulaException("Công thức lồng quá sâu");
			Node left = unary();
			while (true) {
				skipSpaces();
				char op = peekOperator();
				if (op == 0) break;
				int precedence = precedence(op);
				if (precedence < minPrecedence) break;
				advanceOperator(op);
				Node right = expression(precedence + 1);
				left = new Bin(op, left, right);
			}
			depth--;
			return left;
		}
		private Node unary() {
			skipSpaces();
			if (pos < text.length() && text.charAt(pos) == '-') { pos++; return new Neg(unary()); }
			if (pos < text.length() && text.charAt(pos) == '+') { pos++; return unary(); }
			return primary();
		}
		private Node primary() {
			skipSpaces();
			if (pos >= text.length()) throw new FormulaException("Công thức kết thúc đột ngột");
			char c = text.charAt(pos);
			if (c == '(') {
				pos++;
				Node inner = expression(0);
				skipSpaces();
				if (pos >= text.length() || text.charAt(pos) != ')') throw new FormulaException("Thiếu dấu )");
				pos++;
				return inner;
			}
			if (Character.isDigit(c) || c == '.') return number();
			if (Character.isLetter(c) || c == '_') return identifier();
			throw new FormulaException("Ký tự không hợp lệ '" + c + "' tại vị trí " + pos);
		}
		private Node number() {
			int start = pos;
			while (pos < text.length() && (Character.isDigit(text.charAt(pos)) || text.charAt(pos) == '.')) pos++;
			try { return new Num(new BigDecimal(text.substring(start, pos))); }
			catch (NumberFormatException ex) { throw new FormulaException("Số không hợp lệ: " + text.substring(start, pos)); }
		}
		private Node identifier() {
			int start = pos;
			while (pos < text.length() && (Character.isLetterOrDigit(text.charAt(pos)) || text.charAt(pos) == '_')) pos++;
			String name = text.substring(start, pos);
			skipSpaces();
			if (pos < text.length() && text.charAt(pos) == '(') {
				String function = name.toUpperCase(Locale.ROOT);
				if (!FUNCTIONS.contains(function)) throw new FormulaException("Hàm không hỗ trợ: " + name);
				pos++;
				List<Node> args = new ArrayList<>();
				skipSpaces();
				if (pos < text.length() && text.charAt(pos) == ')') { pos++; }
				else {
					while (true) {
						args.add(expression(0));
						skipSpaces();
						if (pos < text.length() && text.charAt(pos) == ',') { pos++; continue; }
						if (pos < text.length() && text.charAt(pos) == ')') { pos++; break; }
						throw new FormulaException("Thiếu dấu ) hoặc , trong lời gọi " + name);
					}
				}
				checkArity(function, args.size());
				return new Call(function, args);
			}
			variables.add(name);
			return new Var(name);
		}
		private static void checkArity(String function, int count) {
			boolean ok = switch (function) {
				case "IF" -> count == 3;
				case "MIN", "MAX" -> count >= 2;
				case "ABS", "FLOOR", "CEIL", "THUE_LUY_TIEN" -> count == 1;
				case "ROUND" -> count == 1 || count == 2;
				default -> false;
			};
			if (!ok) throw new FormulaException("Sai số tham số của " + function);
		}
		private void skipSpaces() { while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) pos++; }
		/** Trả mã một ký tự cho toán tử; '<=' → 'l', '>=' → 'g', '==' → '=', '!=' → '!'. */
		private char peekOperator() {
			if (pos >= text.length()) return 0;
			char c = text.charAt(pos);
			char next = pos + 1 < text.length() ? text.charAt(pos + 1) : 0;
			return switch (c) {
				case '+', '-', '*', '/' -> c;
				case '<' -> next == '=' ? 'l' : '<';
				case '>' -> next == '=' ? 'g' : '>';
				case '=' -> next == '=' ? '=' : 0;
				case '!' -> next == '=' ? '!' : 0;
				default -> 0;
			};
		}
		private void advanceOperator(char op) { pos += (op == 'l' || op == 'g' || op == '=' || op == '!') ? 2 : 1; }
		private static int precedence(char op) {
			return switch (op) { case '+', '-' -> 2; case '*', '/' -> 3; default -> 1; };
		}
		void expectEnd() {
			skipSpaces();
			if (pos < text.length()) throw new FormulaException("Ký tự thừa tại vị trí " + pos + ": '" + text.charAt(pos) + "'");
		}
	}

	/**
	 * Sắp xếp topo các thành phần theo phụ thuộc (mỗi biến trùng tên thành phần khác là một cạnh).
	 * Biến không phải thành phần coi là biến đầu vào của hệ thống. Vòng lặp báo lỗi lúc lưu công thức.
	 */
	static List<String> topologicalOrder(java.util.Map<String, Set<String>> dependencies) {
		List<String> order = new ArrayList<>();
		Set<String> done = new LinkedHashSet<>(), visiting = new LinkedHashSet<>();
		for (String node : dependencies.keySet()) visit(node, dependencies, done, visiting, order);
		return order;
	}
	private static void visit(String node, java.util.Map<String, Set<String>> deps, Set<String> done,
			Set<String> visiting, List<String> order) {
		if (done.contains(node)) return;
		if (!visiting.add(node)) throw new FormulaException("Công thức tham chiếu vòng: " + String.join(" → ", visiting) + " → " + node);
		for (String dependency : deps.getOrDefault(node, Set.of()))
			if (deps.containsKey(dependency)) visit(dependency, deps, done, visiting, order);
		visiting.remove(node);
		done.add(node);
		order.add(node);
	}
}
