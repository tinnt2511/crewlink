package vn.crewlink.post.internal;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Sinh {@code body_html} từ {@code body_json} (cây ProseMirror/TipTap) thay vì nhận HTML từ client rồi lọc
 * (ADR-003): chỉ node/mark trong danh sách trắng được dịch sang thẻ cố định, mọi chữ đều được escape, nên HTML
 * đầu ra không thể chứa script/thuộc tính lạ dù client gửi gì. Node lạ bị từ chối thay vì lặng lẽ bỏ, để tác giả
 * không mất nội dung mà không biết.
 */
final class BlogBodyRenderer {

	static final int MAX_JSON_CHARS = 512 * 1024;
	static final int MAX_DEPTH = 32;
	static final int WORDS_PER_MINUTE = 200;

	private static final Map<String, String> BLOCKS = Map.of(
			"paragraph", "p",
			"blockquote", "blockquote",
			"bulletList", "ul",
			"listItem", "li");
	private static final Map<String, String> MARKS = Map.of(
			"bold", "strong",
			"italic", "em",
			"underline", "u",
			"strike", "s",
			"code", "code");
	private static final Pattern SAFE_HREF = Pattern.compile("^(https?://|mailto:)[^\\s]+$", Pattern.CASE_INSENSITIVE);
	private static final Pattern LANGUAGE = Pattern.compile("^[a-z0-9+#-]{1,30}$");

	/** {@code mediaIds}: ảnh nhúng, service kiểm tra chúng thuộc blog; {@code plainText} để tính thời gian đọc. */
	record Rendered(String html, String plainText, Set<UUID> mediaIds, short readingTimeMin) {}

	private BlogBodyRenderer() {
	}

	static Rendered render(JsonNode doc, int jsonLength) {
		if (jsonLength > MAX_JSON_CHARS) throw new IllegalArgumentException("Nội dung blog quá lớn");
		if (doc == null || !doc.isObject() || !"doc".equals(type(doc))) {
			throw new IllegalArgumentException("Nội dung blog phải là tài liệu rich-text (type = doc)");
		}
		var state = new State();
		children(doc, state, 1);
		String text = state.text.toString().strip();
		int words = text.isEmpty() ? 0 : text.split("\\s+").length;
		short minutes = (short) Math.max(1, (words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE);
		return new Rendered(state.html.toString(), text, state.mediaIds, minutes);
	}

	private static final class State {
		final StringBuilder html = new StringBuilder();
		final StringBuilder text = new StringBuilder();
		final Set<UUID> mediaIds = new LinkedHashSet<>();
	}

	private static void children(JsonNode node, State state, int depth) {
		JsonNode content = node.get("content");
		if (content == null || content.isNull()) return;
		if (!content.isArray()) throw new IllegalArgumentException("Thuộc tính content phải là mảng");
		for (JsonNode child : content.values()) node(child, state, depth + 1);
	}

	private static void node(JsonNode node, State state, int depth) {
		if (depth > MAX_DEPTH) throw new IllegalArgumentException("Nội dung blog lồng quá sâu");
		if (!node.isObject()) throw new IllegalArgumentException("Khối nội dung không hợp lệ");
		String type = type(node);
		String tag = BLOCKS.get(type);
		if (tag != null) {
			state.html.append('<').append(tag).append('>');
			children(node, state, depth);
			state.html.append("</").append(tag).append('>');
			state.text.append('\n');
			return;
		}
		switch (type) {
			case "text" -> text(node, state);
			case "heading" -> {
				int level = Math.min(6, Math.max(1, attrs(node).path("level").asInt(2)));
				state.html.append("<h").append(level).append('>');
				children(node, state, depth);
				state.html.append("</h").append(level).append('>');
				state.text.append('\n');
			}
			case "orderedList" -> {
				int start = attrs(node).path("start").asInt(1);
				state.html.append(start > 1 ? "<ol start=\"" + start + "\">" : "<ol>");
				children(node, state, depth);
				state.html.append("</ol>");
			}
			case "codeBlock" -> {
				String language = string(attrs(node), "language");
				state.html.append(language != null && LANGUAGE.matcher(language).matches()
						? "<pre><code class=\"language-" + language + "\">" : "<pre><code>");
				children(node, state, depth);
				state.html.append("</code></pre>");
				state.text.append('\n');
			}
			case "hardBreak" -> {
				state.html.append("<br>");
				state.text.append('\n');
			}
			case "horizontalRule" -> state.html.append("<hr>");
			case "image" -> image(node, state);
			default -> throw new IllegalArgumentException("Nội dung có khối không hỗ trợ: " + type);
		}
	}

	private static void text(JsonNode node, State state) {
		String value = string(node, "text");
		if (value == null) throw new IllegalArgumentException("Khối text thiếu nội dung");
		StringBuilder open = new StringBuilder();
		StringBuilder close = new StringBuilder();
		JsonNode marks = node.get("marks");
		if (marks != null && marks.isArray()) {
			for (JsonNode mark : marks.values()) {
				String markType = type(mark);
				String tag = MARKS.get(markType);
				if (tag != null) {
					open.append('<').append(tag).append('>');
					close.insert(0, "</" + tag + ">");
				} else if ("link".equals(markType)) {
					String href = string(attrs(mark), "href");
					if (href == null || !SAFE_HREF.matcher(href).matches()) {
						throw new IllegalArgumentException("Liên kết chỉ chấp nhận http, https hoặc mailto");
					}
					open.append("<a href=\"").append(escape(href)).append("\" rel=\"noopener noreferrer nofollow\" target=\"_blank\">");
					close.insert(0, "</a>");
				} else {
					throw new IllegalArgumentException("Định dạng chữ không hỗ trợ: " + markType);
				}
			}
		}
		state.html.append(open).append(escape(value)).append(close);
		state.text.append(value);
	}

	/**
	 * Ảnh blog nằm ở storage riêng tư, URL ký sống ngắn nên không ghi cứng vào HTML: chỉ ghi {@code data-media-id},
	 * client đổi sang URL qua GET .../media/{mediaId}/url khi hiển thị.
	 */
	private static void image(JsonNode node, State state) {
		String raw = string(attrs(node), "mediaId");
		UUID mediaId;
		try {
			mediaId = UUID.fromString(raw == null ? "" : raw);
		} catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("Ảnh trong nội dung phải tham chiếu mediaId đã tải lên blog");
		}
		String alt = string(attrs(node), "alt");
		state.mediaIds.add(mediaId);
		state.html.append("<img data-media-id=\"").append(mediaId).append("\" alt=\"").append(escape(alt == null ? "" : alt)).append("\">");
	}

	private static String type(JsonNode node) {
		String type = string(node, "type");
		if (type == null) throw new IllegalArgumentException("Khối nội dung thiếu type");
		return type;
	}

	private static JsonNode attrs(JsonNode node) {
		JsonNode attrs = node.get("attrs");
		return attrs != null && attrs.isObject() ? attrs : node.path("__missing__");
	}

	private static String string(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value != null && value.isString() ? value.asString() : null;
	}

	private static String escape(String value) {
		StringBuilder out = new StringBuilder(value.length());
		for (char c : value.toCharArray()) {
			switch (c) {
				case '&' -> out.append("&amp;");
				case '<' -> out.append("&lt;");
				case '>' -> out.append("&gt;");
				case '"' -> out.append("&quot;");
				case '\'' -> out.append("&#39;");
				default -> out.append(c);
			}
		}
		return out.toString();
	}
}
