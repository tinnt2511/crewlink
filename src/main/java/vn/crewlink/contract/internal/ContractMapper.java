package vn.crewlink.contract.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface ContractMapper {
	TemplateView toView(ContractTemplate template);
	ContractView toView(ContractDocument document);
	AlertView toView(ContractExpiryAlert alert);
}
