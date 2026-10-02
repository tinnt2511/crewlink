package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
interface WorkflowMapper {
	@Mapping(target = "approverUserIds", source = "approverUserIds")
	FlowResponse toResponse(ApprovalFlow flow, List<UUID> approverUserIds);
	ApprovalRequestResponse toResponse(ApprovalRequest request);
	DecisionResponse toResponse(ApprovalDecision decision);
	DelegationResponse toResponse(ApprovalDelegation delegation);
}
