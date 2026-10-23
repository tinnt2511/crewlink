package vn.crewlink.document;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

@Component
public class DocumentSettings implements SettingPatch {
	public static final SettingKey<Integer> ARCHIVE_AFTER_DAYS = new SettingKey<>(
			"document.archive.after_days", Integer.class, 30, SettingScope.TENANT,
			SettingType.INTEGER, "Số ngày sau khi hết hiệu lực hoặc bị thay thế thì tự chuyển sang lưu trữ");
	@Override public String module() { return "document"; }
	@Override public List<SettingKey<?>> settings() { return List.of(ARCHIVE_AFTER_DAYS); }
}
