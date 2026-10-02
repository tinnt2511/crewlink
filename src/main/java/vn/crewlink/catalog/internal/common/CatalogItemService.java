package vn.crewlink.catalog.internal.common;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.catalog.CatalogPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.platform.BusinessConflictException;

@Service
class CatalogItemService {
	private final CatalogItemRepository items;
	private final CatalogItemMapper mapper;
	private final DataScopeService scopes;
	CatalogItemService(CatalogItemRepository items, CatalogItemMapper mapper, DataScopeService scopes) {
		this.items = items; this.mapper = mapper; this.scopes = scopes;
	}
	@Transactional(readOnly = true)
	List<CatalogItemResponse> list(UUID tenantId, CatalogKind kind) {
		scopes.requireCompany(CatalogPermissions.CATALOG_READ, tenantId);
		return (kind == null ? items.findByTenantIdOrderByKindAscCodeAsc(tenantId)
				: items.findByTenantIdAndKindOrderByCode(tenantId, kind)).stream().map(mapper::toResponse).toList();
	}
	@Transactional(readOnly = true)
	CatalogItemResponse get(UUID tenantId, UUID id) {
		scopes.requireCompany(CatalogPermissions.CATALOG_READ, tenantId);
		return mapper.toResponse(find(tenantId, id));
	}
	@Transactional
	CatalogItemResponse create(UUID tenantId, CatalogItemRequest request) {
		scopes.requireCompany(CatalogPermissions.CATALOG_WRITE, tenantId);
		validateShape(request);
		if (items.existsByTenantIdAndKindAndCode(tenantId, request.kind(), request.code()))
			throw new BusinessConflictException("Mã danh mục đã tồn tại");
		return mapper.toResponse(items.save(new CatalogItem(tenantId, request)));
	}
	@Transactional
	CatalogItemResponse update(UUID tenantId, UUID id, CatalogItemRequest request) {
		scopes.requireCompany(CatalogPermissions.CATALOG_WRITE, tenantId);
		CatalogItem item = find(tenantId, id);
		if (item.getKind() != request.kind() || !item.getCode().equals(request.code()))
			throw new IllegalArgumentException("Không được đổi loại hoặc mã danh mục");
		validateShape(request); item.update(request);
		return mapper.toResponse(item);
	}
	private CatalogItem find(UUID tenantId, UUID id) {
		return items.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy danh mục: " + id));
	}
	private void validateShape(CatalogItemRequest request) {
		boolean holiday = request.kind() == CatalogKind.HOLIDAY;
		boolean shift = request.kind() == CatalogKind.WORK_SHIFT;
		if (holiday != (request.holidayDate() != null)
				|| shift != (request.shiftStart() != null && request.shiftEnd() != null)
				|| (!shift && (request.shiftStart() != null || request.shiftEnd() != null))) {
			throw new IllegalArgumentException("Ngày lễ/giờ ca không khớp loại danh mục");
		}
	}
}
