package vn.crewlink.audit.internal;

import java.util.List;

record AuditSearchResponse(List<AuditEntryView> items, long total, int page, int size) {}
