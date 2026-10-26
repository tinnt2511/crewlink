package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.FraudSuspectSink;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.platform.BusinessConflictException;

/**
 * Nơi Postgres nhận nghi vấn gian lận từ job đồ thị. Job chạy lại mỗi đêm nên ghi theo khóa đối tượng: nghi vấn đã có thì làm mới
 * điểm và bằng chứng nhưng KHÔNG mở lại nếu HR đã xử lý/bỏ qua (tránh spam cùng một cặp mỗi đêm).
 */
@Service
class FraudSuspectService implements FraudSuspectSink {
	private final FraudSuspectRepository suspects;
	private final AttendanceAccess access;
	private final AuditTrail audit;
	FraudSuspectService(FraudSuspectRepository suspects, AttendanceAccess access, AuditTrail audit) { this.suspects = suspects; this.access = access; this.audit = audit; }

	@Override
	@Transactional
	public int record(UUID tenantId, List<Suspect> found, Instant detectedAt) {
		int created = 0;
		for (Suspect s : found) {
			var existing = suspects.findByTenantIdAndKindAndSubjectKey(tenantId, s.kind(), s.subjectKey());
			FraudSuspect row = existing.orElseGet(() -> new FraudSuspect(tenantId, s.kind(), s.subjectKey()));
			row.refresh(s.employeeIds(), s.riskScore(), s.windowFrom(), s.windowTo(), s.evidence(), detectedAt);
			suspects.save(row);
			if (existing.isEmpty()) created++;
		}
		return created;
	}

	@Transactional(readOnly = true)
	List<SuspectView> list(UUID tenantId, String status) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_AUDIT, tenantId);
		if (status != null && !Set.of("OPEN", "RESOLVED", "DISMISSED").contains(status)) throw new IllegalArgumentException("Trạng thái không hợp lệ");
		return (status == null ? suspects.findByTenantIdOrderByRiskScoreDescDetectedAtDesc(tenantId)
				: suspects.findByTenantIdAndStatusOrderByRiskScoreDescDetectedAtDesc(tenantId, status)).stream().map(FraudSuspectService::view).toList();
	}

	@Transactional
	SuspectView resolve(UUID tenantId, UUID id, String status, String note) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_AUDIT, tenantId);
		if (!Set.of("RESOLVED", "DISMISSED").contains(status)) throw new IllegalArgumentException("Trạng thái xử lý phải là RESOLVED hoặc DISMISSED");
		FraudSuspect row = suspects.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy nghi vấn"));
		if (!row.getStatus().equals("OPEN")) throw new BusinessConflictException("Nghi vấn đã được xử lý");
		row.close(status, note, access.userId(), Instant.now());
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_FRAUD_SUSPECT, row.getId(), AuditActions.UPDATED, Set.of("status", "resolutionNote"));
		return view(row);
	}

	private static SuspectView view(FraudSuspect s) {
		return new SuspectView(s.getId(), s.getKind(), s.getEmployeeIds(), s.getRiskScore(), s.getWindowFrom(), s.getWindowTo(), s.getEvidence(),
				s.getStatus(), s.getResolutionNote(), s.getResolvedAt(), s.getDetectedAt());
	}
	record SuspectView(UUID id, String kind, List<UUID> employeeIds, double riskScore, Instant windowFrom, Instant windowTo,
			Map<String, Object> evidence, String status, String resolutionNote, Instant resolvedAt, Instant detectedAt) {}
}
