package vn.crewlink.platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.ClassPathResource;

/**
 * Thứ tự khởi tạo module, đọc từ {@code vn/crewlink/platform/module-order.txt}.
 * Seeder chạy theo thứ tự này để tránh lỗi "not found" khi bản ghi tham chiếu chưa tồn tại.
 */
final class ModuleOrder {

	static final String RESOURCE = "vn/crewlink/platform/module-order.txt";

	private ModuleOrder() {
	}

	static List<String> load() {
		try (var reader = new BufferedReader(new InputStreamReader(
				new ClassPathResource(RESOURCE).getInputStream(), StandardCharsets.UTF_8))) {
			return reader.lines().map(String::strip)
					.filter(line -> !line.isEmpty() && !line.startsWith("#"))
					.toList();
		}
		catch (IOException e) {
			throw new IllegalStateException("Không đọc được " + RESOURCE, e);
		}
	}

	/** Vị trí của module; ném lỗi nếu module chưa được khai báo trong module-order.txt. */
	static int indexOf(List<String> order, String module) {
		int index = order.indexOf(module);
		if (index < 0) {
			throw new IllegalStateException("Module [" + module + "] chưa khai báo trong " + RESOURCE);
		}
		return index;
	}

	/** Tên module từ URI resource dạng .../vn/crewlink/{module}/db/... */
	static String moduleOf(String uri) {
		int idx = uri.indexOf("vn/crewlink/");
		String rest = uri.substring(idx + "vn/crewlink/".length());
		return rest.substring(0, rest.indexOf('/'));
	}
}
