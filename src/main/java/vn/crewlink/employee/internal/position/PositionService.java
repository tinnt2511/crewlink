package vn.crewlink.employee.internal.position;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

record CreatePositionRequest(
		@NotNull UUID orgUnitId,
		@NotNull UUID jobLevelId,
		@NotBlank String title,
		Integer headcount) {
}

record PositionResponse(
		UUID id,
		UUID orgUnitId,
		UUID jobLevelId,
		String title,
		Integer headcount) {
}

record JobLevelResponse(
		UUID id,
		String code,
		String name,
		int rank) {
}

@Service
class PositionService {

	private final PositionRepository positionRepository;
	private final JobLevelRepository jobLevelRepository;

	PositionService(PositionRepository positionRepository, JobLevelRepository jobLevelRepository) {
		this.positionRepository = positionRepository;
		this.jobLevelRepository = jobLevelRepository;
	}

	@Transactional
	PositionResponse createPosition(CreatePositionRequest request) {
		int headcount = request.headcount() != null && request.headcount() > 0 ? request.headcount() : 1;
		Position position = positionRepository.save(new Position(
				request.orgUnitId(),
				request.jobLevelId(),
				request.title(),
				headcount));
		return toResponse(position);
	}

	@Transactional(readOnly = true)
	List<PositionResponse> listPositions(UUID orgUnitId) {
		List<Position> list = orgUnitId != null
				? positionRepository.findByOrgUnitId(orgUnitId)
				: positionRepository.findAll();
		return list.stream().map(this::toResponse).toList();
	}

	@Transactional(readOnly = true)
	List<JobLevelResponse> listJobLevels() {
		return jobLevelRepository.findAll().stream()
				.map(j -> new JobLevelResponse(j.getId(), j.getCode(), j.getName(), j.getRank()))
				.toList();
	}

	private PositionResponse toResponse(Position p) {
		return new PositionResponse(p.getId(), p.getOrgUnitId(), p.getJobLevelId(), p.getTitle(), p.getHeadcount());
	}
}

@RestController
@RequestMapping("/api/employees/positions")
class PositionController {

	private final PositionService positionService;

	PositionController(PositionService positionService) {
		this.positionService = positionService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('EMPLOYEE_READ')")
	List<PositionResponse> listPositions(@RequestParam(required = false) UUID orgUnitId) {
		return positionService.listPositions(orgUnitId);
	}

	@GetMapping("/job-levels")
	@PreAuthorize("hasAuthority('EMPLOYEE_READ')")
	List<JobLevelResponse> listJobLevels() {
		return positionService.listJobLevels();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('EMPLOYEE_WRITE')")
	PositionResponse createPosition(@Valid @RequestBody CreatePositionRequest request) {
		return positionService.createPosition(request);
	}
}
