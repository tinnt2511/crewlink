package vn.crewlink.workflow.internal;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Quét định kỳ các đơn ORG_TREE quá hạn để leo thang; chạy lại hay chạy song song nhiều instance đều an toàn. */
@Component
class ApprovalEscalationJob {
	private static final Logger log = LoggerFactory.getLogger(ApprovalEscalationJob.class);
	private final ApprovalEscalationService service;
	private final FlowRetargetService retarget;
	ApprovalEscalationJob(ApprovalEscalationService service, FlowRetargetService retarget) {
		this.service = service; this.retarget = retarget;
	}

	@Scheduled(fixedDelayString = "${crewlink.workflow.escalation-delay-ms:300000}",
			initialDelayString = "${crewlink.workflow.escalation-initial-delay-ms:60000}")
	void run() {
		try {
			retarget.retargetPending();
			int escalated = service.escalateOverdue(Instant.now());
			if (escalated > 0) log.info("Đã leo thang {} đơn duyệt quá hạn", escalated);
		}
		catch (RuntimeException ex) {
			log.warn("Quét đơn duyệt quá hạn lỗi, sẽ thử lại ở lượt sau", ex);
		}
	}
}
