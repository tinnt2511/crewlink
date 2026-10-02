package vn.crewlink.audit.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface AuditEntryMapper {
	AuditEntryView toView(AuditEntry entity);
}
