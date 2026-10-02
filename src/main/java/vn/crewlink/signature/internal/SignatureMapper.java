package vn.crewlink.signature.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface SignatureMapper {
	SignatureView toView(SignatureRequest request);
}
