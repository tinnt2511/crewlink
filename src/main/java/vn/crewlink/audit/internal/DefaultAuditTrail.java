package vn.crewlink.audit.internal;

import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditTrail;

@Service
class DefaultAuditTrail implements AuditTrail {
	private final AuditEntryRepository entries;
	DefaultAuditTrail(AuditEntryRepository entries) { this.entries = entries; }
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void record(UUID tenantId, String aggregateType, UUID aggregateId, String action, Set<String> changedFields) {
		if (tenantId == null || aggregateId == null || aggregateType == null || action == null || changedFields == null)
			throw new IllegalArgumentException("Thiếu thông tin nhật ký");
		if (!aggregateType.matches("[A-Z_]{2,80}") || !action.matches("[A-Z_]{2,40}")
				|| changedFields.stream().anyMatch(field -> !field.matches("[a-zA-Z][a-zA-Z0-9_]{0,79}")))
			throw new IllegalArgumentException("Tên hành động/trường không hợp lệ");
		String name = SecurityContextHolder.getContext().getAuthentication() == null
				? null : SecurityContextHolder.getContext().getAuthentication().getName();
		UUID actor = null;
		try { if (name != null) actor = UUID.fromString(name); }
		catch (IllegalArgumentException ignored) { /* Tác vụ hệ thống không có user. */ }
		entries.save(new AuditEntry(tenantId, aggregateType, aggregateId, action,
				String.join(",", new TreeSet<>(changedFields)), actor));
	}
}
