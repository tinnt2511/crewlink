package vn.crewlink.organization.internal.worksite;

import vn.crewlink.iam.DataScopeService;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.organization.WorkSiteChanged;

@Service
class WorkSiteService {

	private final DataScopeService scopes;
	private final WorkSiteRepository workSiteRepository;
	private final ApplicationEventPublisher events;

	WorkSiteService(WorkSiteRepository workSiteRepository, ApplicationEventPublisher events, DataScopeService scopes) {
		this.workSiteRepository = workSiteRepository;
		this.events = events;
		this.scopes = scopes;
	}

	@Transactional
	WorkSiteResponse createWorkSite(CreateWorkSiteRequest request) {
		scopes.requireCompany("WORKSITE_WRITE", request.tenantId());
		WorkSite site = workSiteRepository.save(new WorkSite(
				request.tenantId(),
				request.name(),
				request.address(),
				request.lat(),
				request.lng(),
				request.radiusM()));

		events.publishEvent(new WorkSiteChanged(
				site.getId(),
				site.getTenantId(),
				site.getName(),
				site.getAddress(),
				site.getLat(),
				site.getLng(),
				site.getRadiusM(),
				site.getStatus(),
				Instant.now()));

		return toResponse(site);
	}

	@Transactional
	WorkSiteResponse updateWorkSite(UUID id, UpdateWorkSiteRequest request) {
		WorkSite site = workSiteRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy WorkSite: " + id));

		scopes.requireCompany("WORKSITE_WRITE", site.getTenantId());
		site.updateDetails(
				request.name(),
				request.address(),
				request.lat(),
				request.lng(),
				request.radiusM(),
				request.status());

		WorkSite updated = workSiteRepository.save(site);

		events.publishEvent(new WorkSiteChanged(
				updated.getId(),
				updated.getTenantId(),
				updated.getName(),
				updated.getAddress(),
				updated.getLat(),
				updated.getLng(),
				updated.getRadiusM(),
				updated.getStatus(),
				Instant.now()));

		return toResponse(updated);
	}

	@Transactional(readOnly = true)
	List<WorkSiteResponse> listWorkSites(UUID tenantId) {
		List<WorkSite> sites = tenantId != null
				? workSiteRepository.findByTenantId(tenantId)
				: workSiteRepository.findAll();
		return sites.stream().map(this::toResponse).toList();
	}

	@Transactional(readOnly = true)
	WorkSiteResponse getWorkSite(UUID id) {
		WorkSite site = workSiteRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy WorkSite: " + id));
		return toResponse(site);
	}

	private WorkSiteResponse toResponse(WorkSite site) {
		return new WorkSiteResponse(
				site.getId(),
				site.getTenantId(),
				site.getName(),
				site.getAddress(),
				site.getLat(),
				site.getLng(),
				site.getRadiusM(),
				site.getStatus());
	}
}
