package vn.crewlink.contract;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

@Component
public class ContractSettings implements SettingPatch {
	public static final SettingKey<Integer> EXPIRY_WARNING_DAYS = new SettingKey<>(
			"contract.expiry.warning_days", Integer.class, 30, SettingScope.TENANT,
			SettingType.INTEGER, "Số ngày báo trước khi hợp đồng hết hạn");
	@Override public String module() { return "contract"; }
	@Override public List<SettingKey<?>> settings() { return List.of(EXPIRY_WARNING_DAYS); }
}
