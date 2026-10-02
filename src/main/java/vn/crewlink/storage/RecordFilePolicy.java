package vn.crewlink.storage;

import java.util.UUID;

/** Module sở hữu hồ sơ tự quyết định quyền truy cập file gắn với hồ sơ đó. */
public interface RecordFilePolicy {
	String module();
	boolean canRead(UUID tenantId, UUID recordId);
	boolean canWrite(UUID tenantId, UUID recordId);
}
