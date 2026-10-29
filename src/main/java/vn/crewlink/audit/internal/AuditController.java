package vn.crewlink.audit.internal;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.UUID;
import java.time.Instant;
import java.time.Duration;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.audit.AuditLabelResolver;
import vn.crewlink.audit.AuditPermissions;
import vn.crewlink.iam.DataScopeService;
import static vn.crewlink.audit.AuditPermissions.AUDIT_READ;

@RestController
@RequestMapping("/api/audit/tenants/{tenantId}/records")
class AuditController {
	private final AuditEntryRepository entries;
	private final AuditEntryMapper mapper;
	private final DataScopeService scopes;
	private final Map<String, AuditLabelResolver> resolvers;
	AuditController(AuditEntryRepository entries, AuditEntryMapper mapper, DataScopeService scopes, List<AuditLabelResolver> resolvers) {
		this.entries = entries; this.mapper = mapper; this.scopes = scopes;
		this.resolvers = resolvers.stream().collect(Collectors.toMap(AuditLabelResolver::aggregateType, Function.identity()));
	}
	@GetMapping("/{type}")
	@PreAuthorize("hasAuthority('" + AUDIT_READ + "')")
	List<AuditRecordSummary> records(@PathVariable UUID tenantId, @PathVariable String type) {
		scopes.requireCompany(AuditPermissions.AUDIT_READ, tenantId);
		var rows = entries.summarizeByType(tenantId, type).stream()
				.map(r -> new AuditRecordSummary((UUID) r[0], ((Number) r[1]).longValue(),
						toInstant(r[2]), (String) r[3], null))
				.sorted(Comparator.comparing(AuditRecordSummary::lastOccurredAt).reversed())
				.limit(500).toList();
		var resolver = resolvers.get(type);
		if (resolver == null) return rows;
		var labels = resolver.labels(tenantId, rows.stream().map(AuditRecordSummary::aggregateId).toList());
		return rows.stream().map(r -> new AuditRecordSummary(r.aggregateId(), r.changeCount(), r.lastOccurredAt(),
				r.lastAction(), labels.getOrDefault(r.aggregateId(), "Hồ sơ đã xóa"))).toList();
	}

	@GetMapping("/{type}/{id}")
	@PreAuthorize("hasAuthority('" + AUDIT_READ + "')")
	List<AuditEntryView> history(@PathVariable UUID tenantId, @PathVariable String type, @PathVariable UUID id) {
		scopes.requireCompany(AuditPermissions.AUDIT_READ, tenantId);
		return entries.findByTenantIdAndAggregateTypeAndAggregateIdOrderByOccurredAtDesc(tenantId, type, id)
				.stream().map(mapper::toView).toList();
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + AUDIT_READ + "')")
	AuditSearchResponse search(@PathVariable UUID tenantId,
			@org.springframework.web.bind.annotation.RequestParam(required = false) String type,
			@org.springframework.web.bind.annotation.RequestParam(required = false) String action,
			@org.springframework.web.bind.annotation.RequestParam(required = false) UUID actorUserId,
			@org.springframework.web.bind.annotation.RequestParam(required = false) Instant from,
			@org.springframework.web.bind.annotation.RequestParam(required = false) Instant to,
			@org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
			@org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
		scopes.requireCompany(AuditPermissions.AUDIT_READ, tenantId);
		if (page < 0 || size < 1 || size > 200) throw new IllegalArgumentException("page/size không hợp lệ");
		Instant fromTime = from == null ? Instant.EPOCH : from;
		Instant toTime = to == null ? Instant.now().plus(Duration.ofDays(365_000)) : to;
		var result = entries.search(tenantId, type, action, actorUserId, fromTime, toTime,
				PageRequest.of(page, size));
		return new AuditSearchResponse(result.getContent().stream().map(mapper::toView).toList(),
				result.getTotalElements(), result.getNumber(), result.getSize());
	}

	private static Instant toInstant(Object value) {
		if (value instanceof Instant i) return i;
		if (value instanceof java.sql.Timestamp t) return t.toInstant();
		if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
		throw new IllegalStateException("Kiểu thời gian không hỗ trợ: " + value.getClass());
	}
}
