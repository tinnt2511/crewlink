package vn.crewlink.employee.internal.position;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.crewlink.employee.internal.access.EmployeeAccess;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_WRITE;

record CreatePositionRequest(@NotNull UUID orgUnitId, @NotNull UUID jobLevelId,
		@NotBlank @Size(max = 255) String title, @Min(1) Integer headcount) {}
record UpdatePositionRequest(@NotNull UUID jobLevelId, @NotBlank @Size(max = 255) String title,
		@NotNull @Min(1) Integer headcount) {}
record PositionResponse(UUID id, UUID orgUnitId, UUID jobLevelId, String title, Integer headcount) {}
record JobLevelRequest(@NotBlank @Size(max = 50) String code, @NotBlank @Size(max = 255) String name,
		@NotNull @Min(0) Integer rank) {}
record JobLevelResponse(UUID id, String code, String name, int rank) {}
record StaffingResponse(UUID positionId, LocalDate atDate, int headcount, int occupied, int vacant, int overstaffed) {}

@Service
class PositionService {
	private final PositionRepository positions;
	private final JobLevelRepository levels;
	private final PositionMapper mapper;
	private final JdbcTemplate jdbc;
	private final EmployeeAccess access;

	PositionService(PositionRepository positions, JobLevelRepository levels, PositionMapper mapper,
			JdbcTemplate jdbc, EmployeeAccess access) {
		this.positions = positions; this.levels = levels; this.mapper = mapper; this.jdbc = jdbc; this.access = access;
	}

	@Transactional
	PositionResponse createPosition(CreatePositionRequest request) {
		access.requireUnit("EMPLOYEE_WRITE", request.orgUnitId());
		level(request.jobLevelId());
		return mapper.position(positions.save(new Position(request.orgUnitId(), request.jobLevelId(),
				request.title(), request.headcount() == null ? 1 : request.headcount())));
	}

	@Transactional
	PositionResponse update(UUID id, UpdatePositionRequest request) {
		Position position = position(id, "EMPLOYEE_WRITE");
		level(request.jobLevelId());
		position.update(request.jobLevelId(), request.title(), request.headcount());
		return mapper.position(position);
	}

	@Transactional(readOnly = true)
	List<PositionResponse> listPositions(UUID orgUnitId) {
		return (orgUnitId == null ? positions.findAll() : positions.findByOrgUnitId(orgUnitId)).stream()
				.filter(p -> access.canReadUnit("EMPLOYEE_READ", p.getOrgUnitId()))
				.map(mapper::position).toList();
	}

	@Transactional(readOnly = true)
	PositionResponse get(UUID id) { return mapper.position(position(id, "EMPLOYEE_READ")); }

	@Transactional
	void delete(UUID id) { positions.delete(position(id, "EMPLOYEE_WRITE")); positions.flush(); }

	@Transactional(readOnly = true)
	StaffingResponse staffing(UUID id, LocalDate atDate) {
		Position p = position(id, "EMPLOYEE_READ");
		LocalDate date = atDate == null ? LocalDate.now() : atDate;
		int occupied = jdbc.queryForObject("""
				SELECT COUNT(DISTINCT employee_id) FROM employee_assignments
				WHERE position_id = ? AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)
				""", Integer.class, id, date, date);
		return new StaffingResponse(id, date, p.getHeadcount(), occupied,
				Math.max(0, p.getHeadcount() - occupied), Math.max(0, occupied - p.getHeadcount()));
	}

	/** Định biên của mọi vị trí đọc được (có thể lọc theo đơn vị) tại một ngày, bằng một truy vấn đếm thay vì gọi từng vị trí. */
	@Transactional(readOnly = true)
	List<StaffingResponse> staffingAll(UUID orgUnitId, LocalDate atDate) {
		LocalDate date = atDate == null ? LocalDate.now() : atDate;
		java.util.Map<UUID, Integer> occupiedBy = new java.util.HashMap<>();
		jdbc.query("""
				SELECT position_id, COUNT(DISTINCT employee_id) AS occupied FROM employee_assignments
				WHERE position_id IS NOT NULL AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)
				GROUP BY position_id
				""", rs -> { occupiedBy.put(rs.getObject("position_id", UUID.class), rs.getInt("occupied")); }, date, date);
		return (orgUnitId == null ? positions.findAll() : positions.findByOrgUnitId(orgUnitId)).stream()
				.filter(p -> access.canReadUnit("EMPLOYEE_READ", p.getOrgUnitId()))
				.map(p -> {
					int occupied = occupiedBy.getOrDefault(p.getId(), 0);
					return new StaffingResponse(p.getId(), date, p.getHeadcount(), occupied,
							Math.max(0, p.getHeadcount() - occupied), Math.max(0, occupied - p.getHeadcount()));
				}).toList();
	}

	@Transactional(readOnly = true)
	List<JobLevelResponse> listJobLevels() { return levels.findAll().stream().map(mapper::level).toList(); }

	@Transactional
	JobLevelResponse createLevel(JobLevelRequest request) {
		access.requireCatalogWrite();
		if (levels.existsByCode(request.code())) throw new IllegalArgumentException("Mã cấp bậc đã tồn tại");
		return mapper.level(levels.save(new JobLevel(request.code(), request.name(), request.rank())));
	}

	@Transactional
	JobLevelResponse updateLevel(UUID id, JobLevelRequest request) {
		access.requireCatalogWrite();
		JobLevel level = level(id);
		if (!level.getCode().equals(request.code())) throw new IllegalArgumentException("Mã cấp bậc không được thay đổi");
		level.update(request.name(), request.rank());
		return mapper.level(level);
	}

	@Transactional
	void deleteLevel(UUID id) { access.requireCatalogWrite(); levels.delete(level(id)); levels.flush(); }

	private JobLevel level(UUID id) {
		return levels.findById(id).orElseThrow(() -> new NoSuchElementException("Không tìm thấy cấp bậc: " + id));
	}

	private Position position(UUID id, String permission) {
		Position p = positions.findById(id).orElseThrow(() -> new NoSuchElementException("Không tìm thấy vị trí: " + id));
		access.requireUnit(permission, p.getOrgUnitId());
		return p;
	}
}

@RestController
@RequestMapping("/api/employees/positions")
class PositionController {
	private final PositionService service;
	PositionController(PositionService service) { this.service = service; }

	@GetMapping
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	List<PositionResponse> list(@RequestParam(required = false) UUID orgUnitId) { return service.listPositions(orgUnitId); }

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	PositionResponse get(@PathVariable UUID id) { return service.get(id); }

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	PositionResponse create(@Valid @RequestBody CreatePositionRequest request) { return service.createPosition(request); }

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	PositionResponse update(@PathVariable UUID id, @Valid @RequestBody UpdatePositionRequest request) { return service.update(id, request); }

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	void delete(@PathVariable UUID id) { service.delete(id); }

	@GetMapping("/staffing")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	List<StaffingResponse> staffingAll(@RequestParam(required = false) UUID orgUnitId, @RequestParam(required = false) LocalDate atDate) {
		return service.staffingAll(orgUnitId, atDate);
	}

	@GetMapping("/{id}/staffing")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	StaffingResponse staffing(@PathVariable UUID id, @RequestParam(required = false) LocalDate atDate) { return service.staffing(id, atDate); }

	@GetMapping("/job-levels")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	List<JobLevelResponse> levels() { return service.listJobLevels(); }

	@PostMapping("/job-levels")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	JobLevelResponse createLevel(@Valid @RequestBody JobLevelRequest request) { return service.createLevel(request); }

	@PutMapping("/job-levels/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	JobLevelResponse updateLevel(@PathVariable UUID id, @Valid @RequestBody JobLevelRequest request) { return service.updateLevel(id, request); }

	@DeleteMapping("/job-levels/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	void deleteLevel(@PathVariable UUID id) { service.deleteLevel(id); }
}
