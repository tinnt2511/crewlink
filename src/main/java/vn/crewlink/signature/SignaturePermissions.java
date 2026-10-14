package vn.crewlink.signature;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class SignaturePermissions implements PermissionPatch {
	public static final String SIGNATURE_READ = "SIGNATURE_READ";
	public static final String SIGNATURE_REQUEST = "SIGNATURE_REQUEST";
	@Override public String module() { return "signature"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(SIGNATURE_READ, "Xem yêu cầu ký số", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(SIGNATURE_REQUEST, "Yêu cầu và xác nhận ký số", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
