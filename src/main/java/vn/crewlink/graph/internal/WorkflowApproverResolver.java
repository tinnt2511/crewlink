package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.crewlink.workflow.ApproverResolver;

/** Cầu nối workflow → chuỗi người duyệt động; không kiểm quyền người gọi vì workflow đã kiểm quyền nộp đơn. */
@Service
class WorkflowApproverResolver implements ApproverResolver {
	private final ApproverChainService chains;
	WorkflowApproverResolver(ApproverChainService chains) { this.chains = chains; }

	@Override
	public List<ResolvedApprover> resolve(UUID tenantId, UUID requesterEmployeeId, LocalDate date, int levels) {
		try {
			return chains.resolve(tenantId, requesterEmployeeId, date, levels).approvers().stream()
					.map(s -> new ResolvedApprover(s.level(), s.orgUnitId(), s.approverEmployeeId(), s.managerEmployeeId(),
							s.delegated(), s.delegationId()))
					.toList();
		}
		catch (NoSuchElementException ex) {
			return List.of(); // chưa thuộc đơn vị nào tại ngày đó
		}
	}
}
