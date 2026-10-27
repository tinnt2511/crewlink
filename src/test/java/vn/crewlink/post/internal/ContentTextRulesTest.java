package vn.crewlink.post.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Quy tắc thuần (không cần Spring/DB): slug, mention, render body blog. */
class ContentTextRulesTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void slugDropsVietnameseAccentsAndSymbols() {
		assertThat(Slugs.of("  Đào tạo An toàn — Quý 3/2026!  ", 100)).isEqualTo("dao-tao-an-toan-quy-3-2026");
		assertThat(Slugs.of("Tiếng Việt có dấu", 9)).isEqualTo("tieng-vie");
		assertThat(Slugs.of("Một-hai", 4)).isEqualTo("mot");
		assertThat(Slugs.of("!!!", 10)).isEmpty();
	}

	@Test
	void mentionsAreDistinctUserIdsInBrackets() {
		UUID a = UUID.randomUUID(), b = UUID.randomUUID();
		assertThat(Mentions.parse("Chào @[" + a + "] và @[" + b + "], nhắc lại @[" + a + "]; @[not-a-uuid] @" + a))
				.containsExactly(a, b);
		StringBuilder many = new StringBuilder();
		for (int i = 0; i <= Mentions.MAX_PER_POST; i++) many.append("@[").append(UUID.randomUUID()).append("] ");
		assertThatThrownBy(() -> Mentions.parse(many.toString())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rendererEscapesTextAndKeepsOnlyWhitelistedMarkup() {
		var rendered = render("""
				{"type":"doc","content":[
				  {"type":"orderedList","attrs":{"start":3},"content":[{"type":"listItem","content":[
				    {"type":"paragraph","content":[{"type":"text","text":"a < b","marks":[{"type":"italic"},{"type":"code"}]}]}]}]},
				  {"type":"codeBlock","attrs":{"language":"java\\" onload=\\"x"},"content":[{"type":"text","text":"int x;"}]},
				  {"type":"paragraph","content":[{"type":"text","text":"dòng 1"},{"type":"hardBreak"},{"type":"text","text":"dòng 2"}]},
				  {"type":"horizontalRule"}
				]}""");
		assertThat(rendered.html()).isEqualTo("<ol start=\"3\"><li><p><em><code>a &lt; b</code></em></p></li></ol>"
				+ "<pre><code>int x;</code></pre><p>dòng 1<br>dòng 2</p><hr>");
		assertThat(rendered.readingTimeMin()).isEqualTo((short) 1);
	}

	@Test
	void readingTimeRoundsUpAt200WordsPerMinute() {
		String words = "từ ".repeat(401).strip();
		var rendered = render("{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"" + words + "\"}]}]}");
		assertThat(rendered.readingTimeMin()).isEqualTo((short) 3);
		assertThat(render("{\"type\":\"doc\"}").html()).isEmpty();
	}

	@Test
	void rendererRejectsUnknownNodesMarksUnsafeLinksAndDeepNesting() {
		for (String bad : new String[] {
				"{\"type\":\"doc\",\"content\":[{\"type\":\"script\"}]}",
				"{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"x\",\"marks\":[{\"type\":\"color\"}]}]}]}",
				"{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"x\",\"marks\":[{\"type\":\"link\",\"attrs\":{\"href\":\"data:text/html,1\"}}]}]}]}",
				"{\"type\":\"doc\",\"content\":[{\"type\":\"image\",\"attrs\":{\"mediaId\":\"x\"}}]}",
				"{\"type\":\"doc\",\"content\":{}}",
				"[]",
				"{\"type\":\"doc\",\"content\":[" + "{\"type\":\"blockquote\",\"content\":[".repeat(40) + "]}".repeat(40) + "]}"}) {
			assertThatThrownBy(() -> render(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
		}
	}

	private static BlogBodyRenderer.Rendered render(String json) {
		JsonNode node = JSON.readTree(json);
		return BlogBodyRenderer.render(node, json.length());
	}
}
