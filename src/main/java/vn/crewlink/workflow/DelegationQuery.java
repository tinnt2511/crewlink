package vn.crewlink.workflow;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Mọi ủy quyền của một công ty (kể cả đã thu hồi) dưới dạng {@link DelegationChanged}, cho job đối soát đồ thị. */
@Service
@Transactional(readOnly = true)
public class DelegationQuery {
	private final JdbcTemplate jdbc;
	public DelegationQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public List<DelegationChanged> snapshot(UUID tenantId) {
		Instant now = Instant.now();
		return jdbc.query("SELECT id, principal_user_id, delegate_user_id, effective_from, effective_to, revoked_at IS NOT NULL FROM approval_delegations WHERE tenant_id = ?",
				(rs, n) -> new DelegationChanged(tenantId, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class), rs.getBoolean(6), now), tenantId);
	}
}
