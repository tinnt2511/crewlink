package vn.crewlink.workflow.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

/**
 * Leo thang đơn ORG_TREE quá hạn: cấp đang chờ quá {@code escalate_after_hours} thì chuyển lên cấp kế tiếp (cấp bị bỏ qua
 * không còn quyết định được). Cấp cuối không còn cấp để leo nên chỉ được đánh dấu để không quét lại.
 * Mỗi đơn xử lý trong transaction riêng, khóa dòng request và kiểm tra lại điều kiện nên chạy song song nhiều instance vẫn an toàn.
 */
@Service
class ApprovalEscalationService {
	private static final Logger log = LoggerFactory.getLogger(ApprovalEscalationService.class);
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transactions;
	private final RequestRepository requests;
	private final RequestStepRepository requestSteps;
	private final FlowRepository flows;
	private final EscalationRepository escalations;
	private final ApprovalService approvals;
	private final NotificationService notifications;
	ApprovalEscalationService(JdbcTemplate jdbc, TransactionTemplate transactions, RequestRepository requests,
			RequestStepRepository requestSteps, FlowRepository flows, EscalationRepository escalations,
			ApprovalService approvals, NotificationService notifications) {
		this.jdbc = jdbc; this.transactions = transactions; this.requests = requests; this.requestSteps = requestSteps;
		this.flows = flows; this.escalations = escalations; this.approvals = approvals; this.notifications = notifications;
	}

	/** @return số đơn đã được chuyển lên cấp kế tiếp */
	int escalateOverdue(Instant now) {
		List<UUID> due = jdbc.query("""
				SELECT r.id FROM approval_requests r
				JOIN approval_flows f ON f.id = r.flow_id
				JOIN approval_request_steps s ON s.request_id = r.id AND s.step_order = r.current_step
				WHERE r.status = 'PENDING' AND r.approver_source = 'ORG_TREE' AND f.escalate_after_hours IS NOT NULL
				AND s.escalated_at IS NULL AND s.assigned_at + f.escalate_after_hours * interval '1 hour' <= ?
				ORDER BY s.assigned_at
				""", (rs, n) -> rs.getObject(1, UUID.class), Timestamp.from(now));
		int escalated = 0;
		for (UUID id : due) {
			try {
				if (Boolean.TRUE.equals(transactions.execute(status -> escalate(id, now)))) escalated++;
			}
			catch (RuntimeException ex) {
				log.warn("Leo thang đơn duyệt {} lỗi, sẽ thử lại ở lượt sau", id, ex);
			}
		}
		return escalated;
	}

	private boolean escalate(UUID requestId, Instant now) {
		ApprovalRequest request = requests.lockById(requestId).orElse(null);
		if (request == null || !request.getStatus().equals("PENDING") || !request.isOrgTree()) return false;
		ApprovalFlow flow = flows.findById(request.getFlowId()).orElse(null);
		ApprovalRequestStep step = requestSteps.findByRequestIdAndStepOrder(requestId, request.getCurrentStep()).orElse(null);
		if (flow == null || flow.getEscalateAfterHours() == null || step == null || step.getEscalatedAt() != null) return false;
		int hours = flow.getEscalateAfterHours();
		if (step.getAssignedAt().plus(Duration.ofHours(hours)).isAfter(now)) return false;
		ApprovalRequestStep next = requestSteps.findByRequestIdAndStepOrder(requestId, request.getCurrentStep() + 1).orElse(null);
		step.escalated(now);
		if (next == null) {
			log.warn("Đơn duyệt {} quá {} giờ ở cấp cuối {}, không còn cấp để leo thang", requestId, hours, step.getStepOrder());
			return false;
		}
		escalations.save(new ApprovalEscalation(requestId, step.getStepOrder(), next.getStepOrder(),
				step.getAssigneeUserId(), next.getAssigneeUserId(), now));
		next.assignedNow(now);
		request.advance();
		approvals.notifyCurrentAssignee(request);
		Map<String, String> params = Map.of("documentType", request.getDocumentType(), "hours", String.valueOf(hours),
				"currentStep", String.valueOf(next.getStepOrder()));
		for (UUID recipient : new java.util.LinkedHashSet<>(List.of(step.getAssigneeUserId(), request.getRequesterUserId())))
			notifications.notify(new NotificationCommand(request.getTenantId(), recipient, "APPROVAL_ESCALATED", params,
					Map.of("path", "/workflow"), null, "workflow:escalated:" + requestId + ":" + step.getStepOrder() + ":" + recipient, null));
		return true;
	}
}
