package vn.crewlink.organization.internal.tenant;

import vn.crewlink.iam.DataScopeService;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import vn.crewlink.organization.TenantCreated;
import org.springframework.transaction.annotation.Transactional;

@Service
class TenantService {

	private final DataScopeService scopes;
	private final TenantRepository tenantRepository;
	private final TenantMapper mapper;
	private final ApplicationEventPublisher events;

	TenantService(TenantRepository tenantRepository, TenantMapper mapper, DataScopeService scopes,
			ApplicationEventPublisher events) {
		this.tenantRepository = tenantRepository;
		this.mapper = mapper;
		this.scopes = scopes;
		this.events = events;
	}

	@Transactional
	TenantResponse createTenant(CreateTenantRequest request) {
		scopes.requireCompany("ORG_UNIT_WRITE", null);
		if (tenantRepository.existsByCode(request.code())) {
			throw new IllegalArgumentException("Mã tenant đã tồn tại: " + request.code());
		}
		Tenant saved = tenantRepository.save(new Tenant(request.code(), request.name()));
		saved.legalDetails(request.taxCode(), request.address(), request.legalRepresentative());
		events.publishEvent(new TenantCreated(saved.getId()));
		return mapper.toResponse(saved);
	}

	@Transactional
	TenantResponse updateTenant(UUID id, UpdateTenantRequest request) {
		scopes.requireCompany("ORG_UNIT_WRITE", id);
		Tenant tenant = tenantRepository.findById(id).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tenant: " + id));
		tenant.rename(request.name());
		tenant.legalDetails(request.taxCode(), request.address(), request.legalRepresentative());
		return mapper.toResponse(tenant);
	}

	@Transactional(readOnly = true)
	List<TenantResponse> listTenants() {
		return tenantRepository.findAll().stream()
				.map(mapper::toResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	TenantResponse getTenant(UUID id) {
		Tenant t = tenantRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tenant: " + id));
		return mapper.toResponse(t);
	}
}
