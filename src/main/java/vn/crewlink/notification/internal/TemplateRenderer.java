package vn.crewlink.notification.internal;

import java.util.Map;

class TemplateRenderer {

	String render(String template, Map<String, String> params) {
		String rendered = template;
		if (params == null) {
			return rendered;
		}
		for (Map.Entry<String, String> entry : params.entrySet()) {
			String value = entry.getValue() == null ? "" : entry.getValue();
			rendered = rendered.replace("${" + entry.getKey() + "}", value);
		}
		return rendered;
	}
}
