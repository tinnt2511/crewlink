package vn.crewlink.audit;

import java.util.Set;
import java.util.UUID;

/** API ghi nhật ký cùng transaction với thay đổi nghiệp vụ. */
public interface AuditTrail {
	void record(UUID tenantId, String aggregateType, UUID aggregateId, String action, Set<String> changedFields);
}
