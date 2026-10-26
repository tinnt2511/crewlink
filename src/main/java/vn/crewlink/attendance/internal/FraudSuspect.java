package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.crewlink.platform.BaseEntity;

/** Nghi vấn chấm hộ/dùng chung thiết bị do job đồ thị sinh ra; HR xử lý bằng cách chuyển trạng thái, không sửa bằng chứng. */
@Entity
@Table(name = "attendance_fraud_suspects")
class FraudSuspect extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 20) private String kind;
	@Column(name = "subject_key", nullable = false, length = 300) private String subjectKey;
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "employee_ids", nullable = false, columnDefinition = "jsonb") private List<UUID> employeeIds;
	@Column(name = "risk_score", nullable = false) private double riskScore;
	@Column(name = "window_from", nullable = false) private Instant windowFrom;
	@Column(name = "window_to", nullable = false) private Instant windowTo;
	@JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> evidence;
	@Column(nullable = false, length = 12) private String status = "OPEN";
	@Column(name = "resolution_note", length = 500) private String resolutionNote;
	@Column(name = "resolved_by") private UUID resolvedBy;
	@Column(name = "resolved_at") private Instant resolvedAt;
	@Column(name = "detected_at", nullable = false) private Instant detectedAt;
	protected FraudSuspect() {}
	FraudSuspect(UUID tenantId, String kind, String subjectKey) { this.tenantId = tenantId; this.kind = kind; this.subjectKey = subjectKey; }

	/** Cập nhật điểm và bằng chứng theo lần phân tích mới nhất; trạng thái xử lý của HR được giữ nguyên. */
	void refresh(List<UUID> employeeIds, double riskScore, Instant windowFrom, Instant windowTo, Map<String, Object> evidence, Instant detectedAt) {
		this.employeeIds = employeeIds; this.riskScore = riskScore; this.windowFrom = windowFrom; this.windowTo = windowTo;
		this.evidence = evidence; this.detectedAt = detectedAt;
	}
	void close(String status, String note, UUID by, Instant at) { this.status = status; this.resolutionNote = note; this.resolvedBy = by; this.resolvedAt = at; }
	UUID getTenantId() { return tenantId; }
	String getKind() { return kind; }
	String getSubjectKey() { return subjectKey; }
	List<UUID> getEmployeeIds() { return employeeIds; }
	double getRiskScore() { return riskScore; }
	Instant getWindowFrom() { return windowFrom; }
	Instant getWindowTo() { return windowTo; }
	Map<String, Object> getEvidence() { return evidence; }
	String getStatus() { return status; }
	String getResolutionNote() { return resolutionNote; }
	UUID getResolvedBy() { return resolvedBy; }
	Instant getResolvedAt() { return resolvedAt; }
	Instant getDetectedAt() { return detectedAt; }
}
