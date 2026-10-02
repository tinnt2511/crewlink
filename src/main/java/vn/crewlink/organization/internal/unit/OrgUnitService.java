package vn.crewlink.organization.internal.unit;

import vn.crewlink.iam.DataScopeService;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.organization.OrgUnitChanged;

/**
 * Nghiệp vụ quản lý cơ cấu tổ chức theo mô hình effective dating:
 * mỗi đơn vị có phiên bản hiệu lực tương ứng. Đóng phiên bản cũ,
 * mở phiên bản mới khi có tái cơ cấu (đổi tên, chuyển cấp, đổi trưởng đơn vị).
 */
@Service
class OrgUnitService {

	private final OrgUnitVersionMapper versionMapper;
	private final DataScopeService scopes;
	private final OrgUnitRepository orgUnitRepository;
	private final OrgUnitVersionRepository versionRepository;
	private final ApplicationEventPublisher events;

	OrgUnitService(OrgUnitRepository orgUnitRepository,
			OrgUnitVersionRepository versionRepository,
			ApplicationEventPublisher events, DataScopeService scopes, OrgUnitVersionMapper versionMapper) {
		this.versionMapper = versionMapper;
		this.orgUnitRepository = orgUnitRepository;
		this.versionRepository = versionRepository;
		this.events = events;
		this.scopes = scopes;
	}

	@Transactional
	OrgUnitResponse createOrgUnit(CreateOrgUnitRequest request) {
		scopes.requireCompany("ORG_UNIT_WRITE", request.tenantId());
		if (orgUnitRepository.existsByTenantIdAndCode(request.tenantId(), request.code())) {
			throw new IllegalArgumentException("Mã đơn vị đã tồn tại trong tổ chức: " + request.code());
		}

		OrgUnit orgUnit = orgUnitRepository.save(new OrgUnit(request.tenantId(), request.code()));

		OrgUnitVersion version = versionRepository.save(new OrgUnitVersion(
				orgUnit.getId(),
				request.parentId(),
				request.name(),
				request.headEmployeeId(),
				request.effectiveFrom()));

		events.publishEvent(new OrgUnitChanged(
				orgUnit.getId(),
				orgUnit.getTenantId(),
				orgUnit.getCode(),
				version.getId(),
				version.getParentId(),
				version.getName(),
				version.getHeadEmployeeId(),
				version.getEffectiveFrom(),
				version.getEffectiveTo(),
				Instant.now()));

		return new OrgUnitResponse(
				orgUnit.getId(),
				orgUnit.getTenantId(),
				orgUnit.getCode(),
				version.getId(),
				version.getName(),
				version.getParentId(),
				version.getHeadEmployeeId(),
				version.getEffectiveFrom(),
				version.getEffectiveTo());
	}

	@Transactional
	OrgUnitResponse updateVersion(UUID orgUnitId, UpdateOrgUnitVersionRequest request) {
		OrgUnit orgUnit = orgUnitRepository.findById(orgUnitId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy OrgUnit: " + orgUnitId));

		scopes.requireCompany("ORG_UNIT_WRITE", orgUnit.getTenantId());

		// Đóng phiên bản hiệu lực hiện tại trước khi tạo mới (tránh vi phạm exclusion constraint)
		versionRepository.findByOrgUnitIdAndEffectiveToIsNull(orgUnitId).ifPresent(current -> {
			current.closeAt(request.effectiveFrom());
			versionRepository.saveAndFlush(current);
		});

		OrgUnitVersion created = versionRepository.save(new OrgUnitVersion(
				orgUnitId,
				request.parentId(),
				request.name(),
				request.headEmployeeId(),
				request.effectiveFrom()));

		events.publishEvent(new OrgUnitChanged(
				orgUnit.getId(),
				orgUnit.getTenantId(),
				orgUnit.getCode(),
				created.getId(),
				created.getParentId(),
				created.getName(),
				created.getHeadEmployeeId(),
				created.getEffectiveFrom(),
				created.getEffectiveTo(),
				Instant.now()));

		return new OrgUnitResponse(
				orgUnit.getId(),
				orgUnit.getTenantId(),
				orgUnit.getCode(),
				created.getId(),
				created.getName(),
				created.getParentId(),
				created.getHeadEmployeeId(),
				created.getEffectiveFrom(),
				created.getEffectiveTo());
	}

	@Transactional(readOnly = true)
	List<OrgUnitResponse> listOrgUnits(UUID tenantId) {
		List<OrgUnit> units = tenantId != null
				? orgUnitRepository.findByTenantId(tenantId)
				: orgUnitRepository.findAll();

		if (units.isEmpty()) {
			return List.of();
		}

		List<UUID> unitIds = units.stream().map(OrgUnit::getId).toList();
		Map<UUID, OrgUnitVersion> activeVersions = new HashMap<>();
		for (OrgUnitVersion v : versionRepository.findActiveAtDate(unitIds, LocalDate.now())) {
			activeVersions.put(v.getOrgUnitId(), v);
		}

		return units.stream().map(u -> {
			OrgUnitVersion v = activeVersions.get(u.getId());
			return new OrgUnitResponse(
					u.getId(),
					u.getTenantId(),
					u.getCode(),
					v != null ? v.getId() : null,
					v != null ? v.getName() : u.getCode(),
					v != null ? v.getParentId() : null,
					v != null ? v.getHeadEmployeeId() : null,
					v != null ? v.getEffectiveFrom() : null,
					v != null ? v.getEffectiveTo() : null);
		}).toList();
	}

	@Transactional(readOnly = true)
	List<OrgUnitTreeNode> getTree(UUID tenantId, LocalDate atDate) {
		LocalDate targetDate = atDate != null ? atDate : LocalDate.now();
		List<OrgUnit> units = tenantId != null
				? orgUnitRepository.findByTenantId(tenantId)
				: orgUnitRepository.findAll();

		if (units.isEmpty()) {
			return List.of();
		}

		List<UUID> unitIds = units.stream().map(OrgUnit::getId).toList();
		List<OrgUnitVersion> versions = versionRepository.findActiveAtDate(unitIds, targetDate);

		Map<UUID, OrgUnitVersion> versionMap = new HashMap<>();
		for (OrgUnitVersion v : versions) {
			versionMap.put(v.getOrgUnitId(), v);
		}

		Map<UUID, OrgUnitTreeNode> nodeMap = new HashMap<>();
		for (OrgUnit u : units) {
			OrgUnitVersion v = versionMap.get(u.getId());
			if (v != null) {
				nodeMap.put(u.getId(), new OrgUnitTreeNode(
						u.getId(),
						u.getTenantId(),
						u.getCode(),
						v.getName(),
						v.getParentId(),
						v.getHeadEmployeeId(),
						v.getEffectiveFrom(),
						v.getEffectiveTo(),
						new ArrayList<>()));
			}
		}

		List<OrgUnitTreeNode> roots = new ArrayList<>();
		for (OrgUnitTreeNode node : nodeMap.values().stream()
				.sorted(java.util.Comparator.comparing(OrgUnitTreeNode::code)
						.thenComparing(OrgUnitTreeNode::id)).toList()) {
			if (node.parentId() != null && nodeMap.containsKey(node.parentId())) {
				nodeMap.get(node.parentId()).children().add(node);
			} else {
				roots.add(node);
			}
		}

		return roots;
	}

	@Transactional(readOnly = true)
	List<OrgUnitVersionResponse> listVersions(UUID orgUnitId) {
		if (!orgUnitRepository.existsById(orgUnitId)) {
			throw new NoSuchElementException("Không tìm thấy OrgUnit: " + orgUnitId);
		}
		return versionRepository.findByOrgUnitIdOrderByEffectiveFromDesc(orgUnitId)
				.stream().map(versionMapper::toResponse).toList();
	}
}
