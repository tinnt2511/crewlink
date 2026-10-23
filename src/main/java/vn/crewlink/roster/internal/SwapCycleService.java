package vn.crewlink.roster.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.roster.RosterPermissions;
import vn.crewlink.roster.ShiftSlotChanged;
import vn.crewlink.roster.SwapCycleValidation;

@Service
class SwapCycleService {
	private final SwapCycleProposalRepository proposals;
	private final SwapCycleStepRepository steps;
	private final SwapCycleParticipantRepository participants;
	private final RosterSlotRepository slots;
	private final ProductionLineRepository lines;
	private final EmployeeQuery employees;
	private final RosterAccess access;
	private final ObjectProvider<SwapCycleValidation> graphValidation;
	private final ApplicationEventPublisher events;

	SwapCycleService(SwapCycleProposalRepository proposals, SwapCycleStepRepository steps,
			SwapCycleParticipantRepository participants, RosterSlotRepository slots, ProductionLineRepository lines,
			EmployeeQuery employees, RosterAccess access, ObjectProvider<SwapCycleValidation> graphValidation,
			ApplicationEventPublisher events) {
		this.proposals = proposals; this.steps = steps; this.participants = participants; this.slots = slots;
		this.lines = lines; this.employees = employees; this.access = access; this.graphValidation = graphValidation; this.events = events;
	}

	@Transactional
	SwapCycleProposalView propose(UUID tenantId, SwapCycleProposalRequest request) {
		access.requireEmployee(RosterPermissions.ROSTER_SWAP, tenantId, request.proposerEmployeeId());
		validateShape(request.steps());
		var employeeIds = request.steps().stream().map(SwapCycleStepRequest::employeeId).collect(Collectors.toSet());
		if (!employeeIds.contains(request.proposerEmployeeId())) throw new BusinessConflictException("Người đề xuất phải tham gia vòng đổi ca");
		requireEmployees(tenantId, employeeIds);
		List<SwapCycleValidation.Step> validationSteps = request.steps().stream()
				.map(s -> new SwapCycleValidation.Step(s.employeeId(), s.givesSlotId(), s.receivesSlotId())).toList();
		for (var s : request.steps()) {
			RosterSlot give = slot(tenantId, s.givesSlotId()), receive = slot(tenantId, s.receivesSlotId());
			if (!give.getMembers().contains(s.employeeId())) throw new BusinessConflictException("Nhân viên không đang giữ ô ca được nhường");
			if (receive.getMembers().isEmpty()) throw new BusinessConflictException("Ô ca nhận phải đang có người giữ");
		}
		SwapCycleValidation validator = graphValidation.getIfAvailable();
		if (validator == null) throw new BusinessConflictException("Chưa sẵn sàng xác minh chu kỳ đổi ca");
		var result = validator.validate(tenantId, validationSteps);
		if (!result.valid()) throw new BusinessConflictException("Chu kỳ đổi ca không hợp lệ: " + String.join("; ", result.reasons()));

		int expiryHours = request.expiryHours() == null ? 24 : request.expiryHours();
		SwapCycleProposal proposal = proposals.saveAndFlush(new SwapCycleProposal(tenantId, request.proposerEmployeeId(),
				Instant.now().plus(Duration.ofHours(expiryHours))));
		for (int i = 0; i < request.steps().size(); i++) {
			var s = request.steps().get(i);
			steps.save(new SwapCycleStepEntity(proposal.getId(), i, s.employeeId(), s.givesSlotId(), s.receivesSlotId()));
			participants.save(new SwapCycleParticipant(proposal.getId(), s.employeeId()));
		}
		return view(proposal);
	}

	/** Toàn công ty (quản lý), hoặc chỉ các đề xuất có {@code employeeId} tham gia (chính nhân viên đó hoặc quản lý công ty). */
	@Transactional
	List<SwapCycleProposalView> list(UUID tenantId, UUID employeeId) {
		if (employeeId == null) access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		else access.requireEmployee(RosterPermissions.ROSTER_READ, tenantId, employeeId);
		return proposals.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
				.filter(p -> employeeId == null || participants.findByCycleIdAndEmployeeId(p.getId(), employeeId).isPresent())
				.map(this::view).toList();
	}

	@Transactional
	SwapCycleProposalView get(UUID tenantId, UUID id) {
		access.requireCompany(RosterPermissions.ROSTER_READ, tenantId);
		return view(proposal(tenantId, id));
	}

	@Transactional
	SwapCycleProposalView respond(UUID tenantId, UUID id, SwapCycleResponseRequest request) {
		SwapCycleProposal proposal = proposal(tenantId, id);
		expireIfNeeded(proposal);
		SwapCycleParticipant participant = participants.findByCycleIdAndEmployeeId(id, request.employeeId())
				.orElseThrow(() -> new BusinessConflictException("Nhân viên không tham gia đề xuất"));
		access.requireEmployee(RosterPermissions.ROSTER_SWAP, tenantId, request.employeeId());
		if (!"PROPOSED".equals(proposal.getStatus())) throw new BusinessConflictException("Đề xuất không còn chờ phản hồi");
		participant.respond("ACCEPT".equals(request.decision()) ? "ACCEPTED" : "REJECTED", request.reason());
		participants.save(participant);
		if ("REJECT".equals(request.decision())) proposal.resolve("REJECTED", request.reason());
		else if (participants.findByCycleIdOrderByEmployeeId(id).stream().allMatch(p -> "ACCEPTED".equals(p.getStatus()))) {
			apply(proposal);
			proposal.resolve("ACCEPTED", "Tất cả người tham gia đã đồng ý");
		}
		return view(proposal);
	}

	@Transactional
	SwapCycleProposalView cancel(UUID tenantId, UUID id, UUID employeeId) {
		SwapCycleProposal proposal = proposal(tenantId, id);
		access.requireEmployee(RosterPermissions.ROSTER_SWAP, tenantId, employeeId);
		if (!employeeId.equals(proposal.getProposerEmployeeId())) throw new BusinessConflictException("Chỉ người đề xuất được huỷ");
		expireIfNeeded(proposal);
		if (!"PROPOSED".equals(proposal.getStatus())) throw new BusinessConflictException("Đề xuất không còn hiệu lực");
		proposal.resolve("CANCELLED", "Người đề xuất đã huỷ");
		return view(proposal);
	}

	private void apply(SwapCycleProposal proposal) {
		List<SwapCycleStepEntity> cycleSteps = steps.findByCycleIdOrderBySequenceNo(proposal.getId());
		Map<UUID, RosterSlot> changed = new HashMap<>();
		for (var step : cycleSteps) {
			RosterSlot give = slot(proposal.getTenantId(), step.getGivesSlotId());
			RosterSlot receive = slot(proposal.getTenantId(), step.getReceivesSlotId());
			if (!give.getMembers().contains(step.getEmployeeId()) || receive.getMembers().contains(step.getEmployeeId()))
				throw new BusinessConflictException("Dữ liệu ca đã thay đổi, không thể áp dụng chu kỳ");
			changed.put(give.getId(), give); changed.put(receive.getId(), receive);
		}
		for (var step : cycleSteps) {
			RosterSlot give = changed.get(step.getGivesSlotId()), receive = changed.get(step.getReceivesSlotId());
			Set<UUID> giveMembers = new HashSet<>(give.getMembers()); giveMembers.remove(step.getEmployeeId()); give.replaceMembers(giveMembers);
			Set<UUID> receiveMembers = new HashSet<>(receive.getMembers()); receiveMembers.add(step.getEmployeeId()); receive.replaceMembers(receiveMembers);
		}
		for (RosterSlot slot : changed.values()) {
			slots.save(slot);
			events.publishEvent(new ShiftSlotChanged(slot.getTenantId(), slot.getId(), slot.getLineId(), slot.getWorkDate(),
					slot.getStartAt(), slot.getEndAt(), Set.copyOf(slot.getMembers()), Instant.now()));
		}
	}

	private SwapCycleProposalView view(SwapCycleProposal proposal) {
		expireIfNeeded(proposal);
		Map<UUID, EmployeeQuery.Summary> people = new HashMap<>();
		steps.findByCycleIdOrderBySequenceNo(proposal.getId()).forEach(s -> people.put(s.getEmployeeId(), employees.summary(s.getEmployeeId())));
		List<SwapCycleStepView> stepViews = steps.findByCycleIdOrderBySequenceNo(proposal.getId()).stream().map(s -> {
			RosterSlot give = slot(proposal.getTenantId(), s.getGivesSlotId()), receive = slot(proposal.getTenantId(), s.getReceivesSlotId());
			return new SwapCycleStepView(s.getEmployeeId(), people.get(s.getEmployeeId()).code(), people.get(s.getEmployeeId()).fullName(),
					give.getId(), give.getWorkDate(), lineName(proposal.getTenantId(), give.getLineId()), give.getStartAt(), give.getEndAt(),
					receive.getId(), receive.getWorkDate(), lineName(proposal.getTenantId(), receive.getLineId()), receive.getStartAt(), receive.getEndAt());
		}).toList();
		List<SwapCycleParticipantView> participantViews = participants.findByCycleIdOrderByEmployeeId(proposal.getId()).stream().map(p -> {
			var person = people.get(p.getEmployeeId());
			return new SwapCycleParticipantView(p.getEmployeeId(), person.code(), person.fullName(), p.getStatus(), p.getRespondedAt(), p.getReason());
		}).toList();
		return new SwapCycleProposalView(proposal.getId(), proposal.getTenantId(), proposal.getStatus(), proposal.getProposerEmployeeId(),
				proposal.getCreatedAt(), proposal.getExpiresAt(), proposal.getResolvedAt(), proposal.getReason(), List.of(), stepViews, participantViews);
	}
	static void validateShape(List<SwapCycleStepRequest> request) {
		if (request.size() < 2 || request.size() > 4) throw new IllegalArgumentException("Chu kỳ phải có 2 đến 4 người");
		Set<UUID> people = new HashSet<>(), gives = new HashSet<>();
		for (int i = 0; i < request.size(); i++) {
			var current = request.get(i); var next = request.get((i + 1) % request.size());
			if (!people.add(current.employeeId()) || !gives.add(current.givesSlotId())) throw new BusinessConflictException("Nhân viên và ô ca phải là duy nhất");
			if (!current.receivesSlotId().equals(next.givesSlotId())) throw new BusinessConflictException("Thứ tự nhận ca không tạo thành vòng khép kín");
		}
	}
	private void expireIfNeeded(SwapCycleProposal proposal) {
		if ("PROPOSED".equals(proposal.getStatus()) && proposal.getExpiresAt().isBefore(Instant.now())) {
			proposal.resolve("EXPIRED", "Đề xuất đã hết hạn");
			proposals.save(proposal);
		}
	}
	private SwapCycleProposal proposal(UUID tenantId, UUID id) { return proposals.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy đề xuất đổi ca")); }
	private RosterSlot slot(UUID tenantId, UUID id) { return slots.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy ô ca: " + id)); }
	private String lineName(UUID tenantId, UUID id) { return lines.findByIdAndTenantId(id, tenantId).map(ProductionLine::getName).orElse("Không xác định"); }
	private void requireEmployees(UUID tenantId, Set<UUID> ids) {
		var found = employees.summaries(ids);
		if (found.size() != ids.size() || found.stream().anyMatch(e -> !tenantId.equals(e.tenantId()) || !"ACTIVE".equals(e.status())))
			throw new BusinessConflictException("Có nhân viên không hoạt động hoặc ngoài tenant");
	}
}
