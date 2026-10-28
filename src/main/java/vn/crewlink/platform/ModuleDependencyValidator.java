package vn.crewlink.platform;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Trình xác thực phụ thuộc module (Module Dependency Validator):
 * Kiểm tra các ràng buộc bắt buộc giữa các module khi ứng dụng khởi động.
 * Nếu Module B yêu cầu Module A mà Module A vắng mặt, dừng hệ thống và báo lỗi.
 */
@Component
public class ModuleDependencyValidator {

	private static final Logger log = LoggerFactory.getLogger(ModuleDependencyValidator.class);
	private static final String BASE_PACKAGE = "vn.crewlink";

	// Khai báo ma trận phụ thuộc mặc định cho các module nghiệp vụ
	private static final Map<String, Set<String>> DEFAULT_DEPENDENCIES = Map.of(
			"employee", Set.of("organization"),
			"graph", Set.of("organization", "employee"),
			"contract", Set.of("employee", "organization", "storage", "signature"),
			"signature", Set.of("storage"),
			"attendance", Set.of("employee", "organization", "workflow", "audit", "leave", "catalog", "iam"),
			"integration", Set.of("attendance", "audit", "organization", "employee"),
			"leave", Set.of("employee", "workflow", "audit", "policy"),
			"catalog", Set.of("organization"),
			"salary", Set.of("catalog"),
			"payroll", Set.of("employee", "organization", "attendance", "salary", "catalog", "audit", "iam", "policy"));

	static Map<String, Set<String>> defaultDependencies() {
		return DEFAULT_DEPENDENCIES;
	}

	private final Map<String, Set<String>> dependencyRules = new HashMap<>(DEFAULT_DEPENDENCIES);

	@EventListener(ContextRefreshedEvent.class)
	public void onApplicationStart(ContextRefreshedEvent event) {
		validateContext(event.getApplicationContext());
	}

	public void validateContext(ApplicationContext context) {
		Set<String> activeModules = discoverActiveModules();
		validateDependencies(activeModules, dependencyRules);
	}

	/**
	 * Kiểm tra tính hợp lệ của danh sách module đang chạy dựa trên quy tắc phụ thuộc.
	 *
	 * @param activeModules danh sách module đang có mặt trong classpath/hệ thống
	 * @param rules         ma trận phụ thuộc (Module -> Các module bắt buộc)
	 * @throws ModuleDependencyException nếu thiếu module bắt buộc
	 */
	public static void validateDependencies(Set<String> activeModules, Map<String, Set<String>> rules) {
		for (Map.Entry<String, Set<String>> entry : rules.entrySet()) {
			String module = entry.getKey();
			Set<String> requiredModules = entry.getValue();

			// Nếu module này đang có mặt trong hệ thống
			if (activeModules.contains(module)) {
				for (String required : requiredModules) {
					if (!activeModules.contains(required)) {
						log.error("Module [{}] yêu cầu Module [{}] nhưng không tìm thấy!", module, required);
						throw new ModuleDependencyException(module, required);
					}
				}
			}
		}
		log.info("Xác thực phụ thuộc giữa các module thành công. Các module đang chạy: {}", activeModules);
	}

	public Set<String> discoverActiveModules() {
		Set<String> modules = new HashSet<>();
		String[] knownModules = {"platform", "organization", "employee", "iam", "graph", "storage",
				"catalog", "workflow", "audit", "contract", "signature", "attendance", "integration", "leave", "policy"};

		for (String mod : knownModules) {
			try {
				Class.forName(BASE_PACKAGE + "." + mod + ".package-info");
				modules.add(mod);
			} catch (ClassNotFoundException ignored) {
				// Module không có trong classpath
			}
		}
		return Collections.unmodifiableSet(modules);
	}
}
