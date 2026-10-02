package vn.crewlink.catalog.internal.legal;

import org.mapstruct.Mapper;
import vn.crewlink.catalog.LegalParameterView;

@Mapper(componentModel = "spring")
interface LegalParameterMapper {
	LegalParameterView toView(LegalParameterVersion version);
}
