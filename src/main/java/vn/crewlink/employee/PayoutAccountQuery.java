package vn.crewlink.employee;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.internal.profile.NationalIdCipher;

/**
 * Tài khoản nhận lương chính đã giải mã cho module lương lập file chuyển khoản.
 * Số tài khoản là dữ liệu nhạy cảm nên chỉ module lương gọi, sau khi đã kiểm quyền xuất file và ghi audit.
 */
@Service
@Transactional(readOnly = true)
public class PayoutAccountQuery {
	public record PayoutAccount(UUID employeeId, String bankName, String bankCode, String branchName,
			String accountHolderName, String accountNumber) {}
	private final JdbcTemplate jdbc;
	private final NationalIdCipher cipher;
	public PayoutAccountQuery(JdbcTemplate jdbc, NationalIdCipher cipher) { this.jdbc = jdbc; this.cipher = cipher; }

	/** Chỉ trả tài khoản chính chưa hủy của nhân viên thuộc đúng tenant; nhân viên thiếu tài khoản không có trong kết quả. */
	public Map<UUID, PayoutAccount> primaryAccounts(UUID tenantId, Collection<UUID> employeeIds) {
		Map<UUID, PayoutAccount> result = new HashMap<>();
		if (employeeIds.isEmpty()) return result;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT b.employee_id, b.encryption_id, b.bank_name, b.bank_code, b.branch_name, "
					+ "b.account_holder_name, b.account_number_enc FROM employee_bank_accounts b JOIN employees e ON e.id = b.employee_id "
					+ "WHERE e.tenant_id = ? AND b.is_primary AND b.archived_at IS NULL AND b.employee_id = ANY (?)");
			ps.setObject(1, tenantId);
			ps.setArray(2, con.createArrayOf("uuid", employeeIds.toArray()));
			return ps;
		}, rs -> {
			UUID employeeId = rs.getObject(1, UUID.class);
			result.put(employeeId, new PayoutAccount(employeeId, rs.getString(3), rs.getString(4), rs.getString(5),
					rs.getString(6), cipher.decrypt(rs.getString(7), rs.getObject(2, UUID.class))));
		});
		return result;
	}
}
