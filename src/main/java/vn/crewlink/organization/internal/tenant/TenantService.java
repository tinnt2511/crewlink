package vn.crewlink.organization.internal.tenant;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TenantService {

	private final TenantRepository tenantRepository;

	TenantService(TenantRepository tenantRepository) {
		this.tenantRepository = tenantRepository;
	}

	@Transactional
	TenantResponse createTenant(CreateTenantRequest request) {
		if (tenantRepository.existsByCode(request.code())) {
			throw new IllegalArgumentException("Mã tenant đã tồn tại: " + request.code());
		}
		Tenant saved = tenantRepository.save(new Tenant(request.code(), request.name()));
		return new TenantResponse(saved.getId(), saved.getCode(), saved.getName());
	}

	@Transactional(readOnly = true)
	List<TenantResponse> listTenants() {
		return tenantRepository.findAll().stream()
				.map(t -> new TenantResponse(t.getId(), t.getCode(), t.getName()))
				.toList();
	}

	@Transactional(readOnly = true)
	TenantResponse getTenant(UUID id) {
		Tenant t = tenantRepository.findById(id)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tenant: " + id));
		return new TenantResponse(t.getId(), t.getCode(), t.getName());
	}
}
