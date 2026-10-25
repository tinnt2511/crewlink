# Module: Policy (`vn.crewlink.policy`)

## I. Bối cảnh nghiệp vụ
Chính sách (lương, làm thêm, phụ cấp, quỹ phép) gắn ở **công ty → đơn vị (đi xuống cây tổ chức) → vị trí → cá nhân**, có ngày hiệu lực. Cần tìm chính sách
**cụ thể nhất** cho một nhân viên tại một ngày và giải thích nguồn gốc (issue #57, tiền đề #78). Postgres là nguồn gốc; Neo4j (`graph`) chỉ là read model.

- **Policy**: loại (`SALARY`, `OVERTIME`, `ALLOWANCE`, `LEAVE` — `PolicyTypes`), tên (duy nhất theo công ty + loại), nội dung `value` là JSON object tự do.
- **PolicyAssignment**: gán một chính sách cho một đối tượng (`PolicyTargetTypes`: `TENANT`, `ORG_UNIT`, `POSITION`, `EMPLOYEE`) trong khoảng `[effectiveFrom, effectiveTo)`.
  Cấp `TENANT` có `targetId` = mã công ty.
- **Ưu tiên**: cá nhân > vị trí > đơn vị gần nhất (đi lên cây tổ chức tại ngày đó) > công ty. Exclusion constraint chặn hai lượt gán cùng loại chồng lấn trên cùng đối tượng,
  nên không có phá hòa trong cùng cấp (không có cột `priority`). Cấp "công trình" chưa được mô hình hóa riêng (dùng đơn vị tổ chức).

## II. Public API & Domain Events (package gốc)
- `PolicyChanged(tenantId, policyId, type, name, value, assignments[{assignmentId, targetType, targetId, effectiveFrom, effectiveTo}], occurredAt)` — **trạng thái đầy đủ** của chính sách
  sau mỗi thay đổi (tạo, gán, kết thúc gán) để consumer thay thế cả tập và replay idempotent.
- `PolicyQuery.resolve(tenantId, employeeId, type, date)` → `Optional<PolicyResolution>`: bộ phân giải tham chiếu trên Postgres. `PolicyResolution.candidates` là mọi lượt gán hiệu lực, cụ thể nhất
  trước (`Candidate.rank()`); phần tử đầu là lượt thắng, kèm `level`, `targetId`, `depth` (số cấp đi lên từ đơn vị của nhân viên), `assignmentId`, hiệu lực.
- `PolicyQuery.resolveAll(tenantId, employeeIds, type, date)` → `Map<employeeId, PolicyResolution>`: phân giải theo lô (một truy vấn lượt gán, một truy vấn vị trí/đơn vị cho cả lô) bằng **cùng** thuật toán `resolve` (chung hàm `pick`); engine lương/phép dùng (issue #87). Nhân viên không có chính sách vắng mặt trong kết quả.
- `PolicyQuery.snapshot()` — mọi chính sách dưới dạng `PolicyChanged`, dùng đối soát Neo4j.
- `PolicyPermissions` (`POLICY_READ`, `POLICY_CONFIGURE`; ADMIN, HR).

## III. Database (`V54__create_policy.sql`)
`policies` (UNIQUE `tenant_id, type, name`; `value` JSONB) và `policy_assignments` (CHECK khoảng ngày; CHECK cấp TENANT thì `target_id = tenant_id`; EXCLUDE gist theo
`tenant_id, policy_type, target_type, target_id, daterange(effective_from, effective_to, '[)')`). `policy_type` lặp ở bảng gán chỉ để constraint dùng được.

## IV. REST API (`/api/policy/tenants/{tenantId}`)
| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| POST | `/policies` | POLICY_CONFIGURE | `{type, name, value}`; trùng tên cùng loại → 409 |
| GET | `/policies?type=` | POLICY_READ | |
| GET | `/policies/{id}` | POLICY_READ | kèm các lượt gán |
| POST | `/policies/{id}/assignments` | POLICY_CONFIGURE | `{targetType, targetId, effectiveFrom, effectiveTo}`; chồng lấn → 409; đối tượng công ty khác → 403 |
| PUT | `/policies/{id}/assignments/{assignmentId}/end` | POLICY_CONFIGURE | `{effectiveTo}`: chỉ rút ngắn, không kéo dài (409), không xóa để giữ lịch sử |
| GET | `/resolve?employeeId&type&date=` | POLICY_READ | chính sách cụ thể nhất trên Postgres; 404 nếu không có |

Mọi thay đổi ghi audit (`POLICY`, `POLICY_ASSIGNMENT`).

## V. Đồ thị
`graph.internal.PolicyProjector` chiếu thành `(:Policy {type, name, value})-[:APPLIES_TO {assignmentId, level, effectiveFrom, effectiveTo}]->(:Employee|:Position|:OrgUnit|:Company)`.
`(:Employee)-[:HOLDS {assignmentId, effectiveFrom, effectiveTo}]->(:Position)` được chiếu từ `EmployeeAssignmentChanged.positionId`. API đồ thị: `GET /api/graph/tenants/{t}/policies/resolve`
(`GRAPH_POLICY_QUERY`), cùng hình dạng và thứ tự với `/resolve` ở trên. Xem [Graph](../graph/README.md).

## VI. Kiểm thử
`PolicyGraphIntegrationTest` (package `vn.crewlink.graph`): thứ tự ưu tiên và nguồn gốc khi gỡ dần từng cấp, hiệu lực theo ngày (tương lai/hết hạn/đầu mút), 180 phép so sánh đồ thị với
bộ phân giải Postgres trên dữ liệu ngẫu nhiên có hạt giống cố định, lỗi 400/401/403/404/409, replay idempotent: `./mvnw test -Dtest=PolicyGraphIntegrationTest`.
