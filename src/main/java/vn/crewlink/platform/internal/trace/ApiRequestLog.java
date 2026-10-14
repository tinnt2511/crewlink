package vn.crewlink.platform.internal.trace;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Một request API đã xử lý — chỉ metadata, không chứa query string/body/token. */
@Entity
@Table(name = "api_request_logs")
class ApiRequestLog extends BaseEntity {

	@Column(name = "trace_id", nullable = false, length = 64)
	private String traceId;

	@Column(name = "http_method", nullable = false, length = 10)
	private String httpMethod;

	@Column(nullable = false, length = 500)
	private String path;

	@Column(nullable = false)
	private int status;

	@Column(name = "duration_ms", nullable = false)
	private long durationMs;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "client_ip", length = 64)
	private String clientIp;

	@Column(name = "user_agent", length = 255)
	private String userAgent;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	protected ApiRequestLog() {}

	ApiRequestLog(ApiRequestTrace trace) {
		this.traceId = trace.traceId();
		this.httpMethod = trace.method();
		this.path = trace.path();
		this.status = trace.status();
		this.durationMs = trace.durationMs();
		this.userId = trace.userId();
		this.clientIp = trace.clientIp();
		this.userAgent = trace.userAgent();
		this.occurredAt = trace.occurredAt();
	}

	public String getTraceId() { return traceId; }
	public String getHttpMethod() { return httpMethod; }
	public String getPath() { return path; }
	public int getStatus() { return status; }
	public long getDurationMs() { return durationMs; }
	public UUID getUserId() { return userId; }
	public String getClientIp() { return clientIp; }
	public String getUserAgent() { return userAgent; }
	public Instant getOccurredAt() { return occurredAt; }
}
