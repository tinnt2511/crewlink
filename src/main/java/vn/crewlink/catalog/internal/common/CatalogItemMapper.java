package vn.crewlink.catalog.internal.common;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface CatalogItemMapper {
	CatalogItemResponse toResponse(CatalogItem item);
}
