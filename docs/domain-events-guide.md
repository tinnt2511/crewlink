# Hướng Dẫn Định Nghĩa & Sử Dụng Domain Events (Spring Modulith + Transactional Outbox)

Tài liệu này quy định chuẩn kiến trúc cho việc định nghĩa (Define), phát sinh (Publish) và lắng nghe (Consume) Domain Events trong dự án CrewLink theo chuẩn **Spring Modulith** và **ADR-006 (Transactional Outbox Pattern)**.

---

## 1. Nguyên Tắc Cốt Lõi (Architecture Principles)

1. **Loose Coupling (Rời rạc giữa các module)**: Các module nghiệp vụ (Organization, Employee, IAM, Attendance...) không được gọi chéo Service/Repository của nhau. Giao tiếp liên module phải thực hiện thông qua **Domain Events**.
2. **Transactional Outbox (ADR-006)**: Bắn event trong cùng transaction của PostgreSQL. Event tự động được lưu trữ vào bảng `event_publication` để đảm bảo không bao giờ mất event ngay cả khi hệ thống hoặc projector downstream gặp sự cố.
3. **Eventual Consistency (Nhất quán sau cùng)**: Các hệ thống chiếu (như Redis cache, Search index, hệ thống chiếu ngoài) được cập nhật bất đồng bộ (**Async / Virtual Threads**) sau khi transaction PostgreSQL commit thành công.

---

## 2. Vị Trí Đặt File & Quy Ước Đặt Tên

Theo cơ chế Module Boundaries của Spring Modulith:
* Thư mục `internal/` là **private** của module, các module khác không thể import.
* **Domain Events BẮT BUỘC phải đặt tại Root Package của module** (public API của module) để các module khác có thể import và lắng nghe.

```text
src/main/java/vn/crewlink/
├── organization/
│   ├── OrgUnitChanged.java        <-- ĐẶT Ở ĐÂY (Root package của module organization)
│   ├── package-info.java
│   └── internal/                  <-- Module khác KHÔNG THỂ import vào đây
│       ├── unit/
│       │   └── OrgUnitService.java
├── employee/
│   ├── EmployeeAssignmentChanged.java  <-- Root package của module employee
│   ├── EmployeeProfileChanged.java     <-- Root package của module employee
│   └── internal/...
└── graph/
    └── internal/
        ├── OrgUnitProjector.java       <-- Lắng nghe OrgUnitChanged
        └── EmployeeProjector.java      <-- Lắng nghe EmployeeAssignmentChanged
```

---

## 3. Cách Định Nghĩa Event (Define Event)

### Quy tắc:
* Luôn sử dụng Java **`record`** để đảm bảo tính bất biến (**immutable**).
* Tên event sử dụng thì quá khứ (`OrgUnitChanged`, `EmployeeAssignmentChanged`, `EmployeeHired`).
* Chỉ mang thông tin định danh và dữ liệu cốt lõi (`id`, `tenantId`, `code`, `effectiveFrom`...), **TUYỆT ĐỐI KHÔNG mang JPA Entity** qua Event.
* Trường thời gian `Instant occurredAt` tự động khởi tạo nếu `null`.

### Ví dụ mẫu:
```java
package vn.crewlink.organization;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Domain event phát sinh khi cấu trúc phòng ban được tạo mới hoặc thay đổi phiên bản (ADR-006).
 */
public record OrgUnitChanged(
		UUID orgUnitId,
		UUID tenantId,
		String code,
		String name,
		UUID parentId,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		Instant occurredAt
) {
	public OrgUnitChanged {
		if (occurredAt == null) {
			occurredAt = Instant.now();
		}
	}
}
```

---

## 4. Cách Phát Sinh Event (Publish Event - Publisher Side)

### Quy tắc:
1. Inject Spring Bean `ApplicationEventPublisher`.
2. Method phát sinh event **BẮT BUỘC có annotation `@Transactional`**.
3. Gọi `eventPublisher.publishEvent(new YourEvent(...))` sau khi lưu dữ liệu vào cơ sở dữ liệu.

```java
package vn.crewlink.organization.internal.unit;

import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.organization.OrgUnitChanged;

@Service
public class OrgUnitService {

	private final OrgUnitRepository orgUnitRepository;
	private final ApplicationEventPublisher eventPublisher;

	public OrgUnitService(OrgUnitRepository orgUnitRepository, ApplicationEventPublisher eventPublisher) {
		this.orgUnitRepository = orgUnitRepository;
		this.eventPublisher = eventPublisher;
	}

	@Transactional
	public OrgUnit createOrgUnit(CreateOrgUnitRequest req) {
		OrgUnit unit = new OrgUnit(req.tenantId(), req.code());
		OrgUnitVersion version = new OrgUnitVersion(unit, req.name(), req.parentId(), req.effectiveFrom());
		unit.getVersions().add(version);

		OrgUnit saved = orgUnitRepository.save(unit);

		// Bắn event vào hệ thống (tự động ghi vào bảng event_publication)
		eventPublisher.publishEvent(new OrgUnitChanged(
				saved.getId(),
				saved.getTenantId(),
				saved.getCode(),
				version.getName(),
				version.getParentId(),
				version.getEffectiveFrom(),
				version.getEffectiveTo(),
				Instant.now()
		));

		return saved;
	}
}
```

---

## 5. Cách Lắng Nghe & Xử Lý Event (Listen / Consume Event - Subscriber Side)

### Quy tắc:
1. Đặt class xử lý (Projector/Listener) bên trong thư mục `internal` của module nhận.
2. Đánh dấu method lắng nghe bằng **`@ApplicationModuleListener`** của Spring Modulith.
   * Annotation này tự động cấu hình: `@Async` + `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`.
   * Đảm bảo chỉ thực thi sau khi transaction gốc commit thành công.
   * Khi method chạy thành công, Spring Modulith tự động cập nhật `completion_date` trong bảng `event_publication`.

> **Lưu ý:** ví dụ dưới đây dùng một projector sang kho ngoài (Neo4j) chỉ để minh họa cơ chế `@ApplicationModuleListener`; module `graph` hiện đọc thẳng Postgres và không còn projector nào.

```java
package vn.crewlink.graph.internal;

import java.util.Map;
import org.neo4j.driver.Driver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.organization.OrgUnitChanged;

@Component
public class OrgUnitProjector {

	private static final Logger log = LoggerFactory.getLogger(OrgUnitProjector.class);
	private final Driver neo4jDriver;

	public OrgUnitProjector(Driver neo4jDriver) {
		this.neo4jDriver = neo4jDriver;
	}

	@ApplicationModuleListener
	public void on(OrgUnitChanged event) {
		log.info("Projecting OrgUnit [{}] to Neo4j graph...", event.code());

		try (var session = neo4jDriver.session()) {
			session.executeWrite(tx -> {
				tx.run("""
					MERGE (o:OrgUnit {id: $id})
					SET o.name = $name, o.code = $code, o.tenantId = $tenantId
					""",
					Map.of(
						"id", event.orgUnitId().toString(),
						"name", event.name(),
						"code", event.code(),
						"tenantId", event.tenantId().toString()
					)
				);

				if (event.parentId() != null) {
					tx.run("""
						MATCH (p:OrgUnit {id: $parentId}), (c:OrgUnit {id: $childId})
						MERGE (p)-[:PARENT_OF]->(c)
						""",
						Map.of("parentId", event.parentId().toString(), "childId", event.orgUnitId().toString())
					);
				}
				return null;
			});
		}
	}
}
```

---

## 6. Sơ Đồ Luồng Hoạt Động (Transactional Outbox Flow)

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant Service as Publisher Service
    participant Postgres as PostgreSQL (App Data)
    participant Outbox as PostgreSQL (event_publication)
    participant Modulith as Spring Modulith Event Router
    participant Listener as @ApplicationModuleListener
    participant Neo4j as Neo4j / Downstream Store

    Client->>Service: Gọi API nghiệp vụ (POST/PUT/DELETE)
    activate Service
    Note over Service,Outbox: Mở Database Transaction
    Service->>Postgres: INSERT / UPDATE bảng nghiệp vụ
    Service->>Outbox: INSERT INTO event_publication (Serialized Event, Status='PUBLISHED')
    Service->>Postgres: COMMIT TRANSACTION
    deactivate Service
    Service-->>Client: Trả kết quả thành công HTTP 200/201 (Non-blocking)

    Note over Modulith,Listener: Bất đồng bộ qua Virtual Thread
    Modulith->>Listener: Kích hoạt on(Event event)
    activate Listener
    Listener->>Neo4j: Đồng bộ Cypher Query / Xử lý downstream
    Neo4j-->>Listener: OK
    Listener->>Outbox: UPDATE event_publication SET completion_date = now()
    deactivate Listener
```

---

## 7. Quy Tắc Viết Unit / Integration Test Cho Event

Khi kiểm thử các luồng có bắn Domain Event xử lý bất đồng bộ (ví dụ chiếu sang một kho ngoài hoặc downstream module):
* Bắt buộc dùng **`Awaitility.await().atMost(...)`** để chờ event xử lý bất đồng bộ.
* Không gọi `session.run(...).single()` vì nếu chưa kịp sync sẽ ném `NoSuchRecordException` khiến Awaitility không retry được; thay vào đó hãy dùng `.list()`.

### Ví dụ Integration Test:
```java
@Test
void testEventSyncToExternalStore() {
    // 1. Gọi API tạo dữ liệu
    ResponseEntity<Map> res = rest.postForEntity("/api/organizations/units", authorized(req), Map.class);
    assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    String orgUnitId = (String) res.getBody().get("id");

    // 2. Chờ kho ngoài đồng bộ qua Event listener (ví dụ minh họa)
    Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
        try (Session session = neo4jDriver.session()) {
            List<Record> records = session.run(
                    "MATCH (o:OrgUnit {id: $id}) RETURN o.name AS name",
                    Map.of("id", orgUnitId)).list();
            assertThat(records).hasSize(1);
            assertThat(records.get(0).get("name").asString()).isEqualTo("Phong Cong Nghe");
        }
    });
}
```
