package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chuyển các đơn FIXED đang chờ (chưa có quyết định nào) sang phiên bản luồng mới đã hiệu lực của cùng loại tài liệu,
 * để đổi người duyệt không bỏ lại đơn cũ ở phiên bản đã RETIRED. Đơn đã có quyết định giữ nguyên phiên bản cũ.
 */
@Service
class FlowRetargetService {
	private static final Logger log = LoggerFactory.getLogger(FlowRetargetService.class);
	private final JdbcTemplate jdbc;
	private final RequestRepository requests;
	private final ApprovalService approvals;
	FlowRetargetService(JdbcTemplate jdbc, RequestRepository requests, ApprovalService approvals) {
		this.jdbc = jdbc; this.requests = requests; this.approvals = approvals;
	}

	/** @return số đơn đã chuyển sang phiên bản mới */
	@Transactional
	int retargetPending() {
		List<UUID> moved = jdbc.query("""
				UPDATE approval_requests r SET flow_id = nf.id, updated_at = now()
				FROM approval_flows old, approval_flows nf
				WHERE r.flow_id = old.id AND r.status = 'PENDING' AND r.approver_source = 'FIXED' AND r.current_step = 1
				AND NOT EXISTS (SELECT 1 FROM approval_decisions d WHERE d.request_id = r.id)
				AND nf.tenant_id = r.tenant_id AND nf.document_type = r.document_type AND nf.version > old.version
				AND nf.status = 'ACTIVE' AND nf.approver_source = 'FIXED'
				AND nf.effective_from <= current_date AND (nf.effective_to IS NULL OR nf.effective_to > current_date)
				AND EXISTS (SELECT 1 FROM approval_steps s WHERE s.flow_id = nf.id)
				RETURNING r.id
				""", (rs, n) -> rs.getObject(1, UUID.class));
		for (UUID id : moved)
			requests.findById(id).ifPresent(approvals::notifyCurrentAssignee);
		if (!moved.isEmpty()) log.info("Đã chuyển {} đơn duyệt đang chờ sang phiên bản luồng mới", moved.size());
		return moved.size();
	}
}
