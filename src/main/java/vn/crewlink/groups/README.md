# Module `groups` — Nhóm nhân sự

Nhóm theo phòng ban, dự án hoặc sở thích. Mỗi nhóm có thành viên với vai trò trong nhóm
(`OWNER`, `ADMIN`, `MEMBER`). Nhóm công khai cho vào thẳng; nhóm riêng tư phải gửi yêu cầu và
chờ chủ nhóm hoặc quản trị nhóm duyệt.

Module chỉ phụ thuộc `platform`, `iam`, `employee`, `audit`. Module sự kiện (lịch họp, hoạt động)
sẽ dùng `GroupMembershipQuery` và lắng nghe `GroupDeleted`, không gọi vào `groups.internal`.

## Quy tắc nghiệp vụ

1. Người tạo nhóm tự động là `OWNER`.
2. Nhóm luôn còn ít nhất một `OWNER`: chủ nhóm cuối cùng không rời nhóm được, cũng không bị hạ vai trò (409).
3. Chỉ `OWNER`/`ADMIN` được sửa nhóm, xem và duyệt yêu cầu tham gia, xoá thành viên.
4. Chỉ `OWNER` được đổi vai trò, xoá nhóm và xoá một chủ nhóm khác. `ADMIN` xoá `OWNER` bị 403.
5. Nhóm riêng tư chỉ cho thành viên xem danh sách thành viên (người ngoài nhận 403).
6. Mỗi cặp nhóm–nhân viên chỉ có một yêu cầu `PENDING` (unique index một phần).
   `OWNER`/`ADMIN` có thể thêm thẳng nhân viên đang hoạt động cùng công ty vào nhóm; nếu người đó đang có
   yêu cầu `PENDING` thì yêu cầu được đánh dấu `APPROVED` luôn.
7. Xoá nhóm là xoá mềm (`deleted_at`); nhóm đã xoá trả 404 ở mọi API.
8. Đổi vai trò dùng effective dating: đóng bản ghi cũ ở `group_member_role_history`, mở bản ghi mới;
   exclusion constraint chặn hai vai trò hiệu lực cùng lúc.

## Quyền (`GroupPermissions`)

| Mã | Ý nghĩa | Role mặc định |
|---|---|---|
| `GROUP_READ` | Xem nhóm và thành viên | ADMIN, HR, MANAGER, EMPLOYEE |
| `GROUP_CREATE` | Tạo nhóm | ADMIN, HR, MANAGER |
| `GROUP_JOIN` | Tham gia nhóm, quản lý nhóm mình phụ trách | ADMIN, HR, MANAGER, EMPLOYEE |

Quyền "trong nhóm" (chủ nhóm, quản trị nhóm) không phải permission IAM; `GroupAccess` kiểm tra
qua bảng `group_members`. Sau khi thêm/đổi quyền, chạy `./crew upgrade`.

## Public API và Domain Events

| Kiểu | Tên | Nội dung |
|---|---|---|
| Service | `GroupMembershipQuery` | `roleOf(tenantId, groupId, employeeId)`, `canManage(...)`, `isActive(tenantId, groupId)`, `groupIdsOf(tenantId, employeeId)`, `memberIds(tenantId, groupId)`, `names(tenantId, groupIds)` (dùng bởi module `events`) |
| Event | `GroupMembershipChanged` | `tenantId, groupId, employeeId, role, occurredAt` — `role = null` khi rời nhóm |
| Event | `GroupDeleted` | `tenantId, groupId, occurredAt` |

Event phát trong transaction nghiệp vụ, qua outbox của Spring Modulith. Consumer dùng
`@ApplicationModuleListener` và phải idempotent.

## Database (`db/migration/V67__create_groups.sql`)

| Bảng | Vai trò |
|---|---|
| `employee_groups` | Nhóm; `deleted_at` cho xoá mềm; `parent_id` cho cây nhóm |
| `group_members` | Vai trò hiện hành, unique `(group_id, employee_id)` |
| `group_member_role_history` | Lịch sử vai trò, exclusion constraint chống chồng lấn |
| `group_join_requests` | Yêu cầu vào nhóm riêng tư |

Tên `employee_groups` để tránh từ khoá `GROUPS` của PostgreSQL.

## REST API

Base: `/api/groups/tenants/{tenantId}/groups`

| Method | Path | Quyền | Body / kết quả |
|---|---|---|---|
| POST | `/` | GROUP_CREATE | `{name, description?, type, visibility, parentId?}` → 201 `GroupView` |
| GET | `/?q=` | GROUP_READ | `GroupView[]` |
| GET | `/mine` | GROUP_READ | Nhóm của tôi |
| GET | `/{groupId}` | GROUP_READ | `GroupView` |
| PUT | `/{groupId}` | GROUP_JOIN + OWNER/ADMIN | `{name?, description?, visibility?}` |
| DELETE | `/{groupId}` | GROUP_JOIN + OWNER | 204 |
| POST | `/{groupId}/join` | GROUP_JOIN | `{joined, requestId}` |
| GET | `/{groupId}/membership` | GROUP_READ | Vai trò của người gọi và yêu cầu đang chờ: `{role, pendingRequestId}` |
| GET | `/{groupId}/requests` | GROUP_JOIN + OWNER/ADMIN | Yêu cầu đang chờ |
| PUT | `/{groupId}/requests/{requestId}` | GROUP_JOIN + OWNER/ADMIN | `{approve}` |
| GET | `/{groupId}/members` | GROUP_READ | `GroupMemberView[]` (có tên nhân viên) |
| POST | `/{groupId}/members` | GROUP_JOIN + OWNER/ADMIN | `{employeeId}` → 201, thêm với vai trò MEMBER |
| PUT | `/{groupId}/members/{employeeId}/role` | GROUP_JOIN + OWNER | `{role}` |
| DELETE | `/{groupId}/members/{employeeId}` | GROUP_JOIN (tự rời) hoặc OWNER/ADMIN | 204 |

Mã lỗi: 400 dữ liệu sai, 401 thiếu token, 403 thiếu quyền, 404 không thấy nhóm/thành viên, 409 vi phạm quy tắc.

## Đồ thị Neo4j

Chưa có projector. Khi làm, module `graph` lắng nghe `GroupMembershipChanged` để `MERGE`
quan hệ `(:Employee)-[:MEMBER_OF {role}]->(:Group)` và xoá quan hệ khi `role = null`.

## Test

```bash
./mvnw -Dtest=GroupIntegrationTest test
./mvnw clean verify
```

`GroupIntegrationTest` kiểm tra vòng đời nhóm công khai, duyệt nhóm riêng tư, xoá mềm, lịch sử
vai trò trong PostgreSQL, trạng thái yêu cầu của chính mình, thêm thành viên trực tiếp và các lỗi 400/401/403/404/409.
