# Module `events` — Lịch họp và lịch hoạt động

Sự kiện thuộc một nhóm (module `groups`) hoặc toàn công ty. Hỗ trợ sự kiện lặp, trả lời tham dự theo từng
buổi, cảnh báo trùng lịch, nhắc lịch qua thông báo và điểm danh.

Phụ thuộc: `platform`, `iam`, `employee`, `groups` (qua `GroupMembershipQuery` và domain event),
`organization` (múi giờ công ty `company.timezone`), `audit`; gửi thông báo qua `NotificationService`
(module `notification`).

## Đối tượng sự kiện (`audience`)

| Giá trị | Ai thấy và trả lời | Ai tạo / sửa / huỷ |
|---|---|---|
| `GROUP` | Mọi thành viên nhóm | Chủ nhóm, quản trị nhóm |
| `INVITED` | Người được mời (phải là thành viên nhóm), người tạo, chủ nhóm/quản trị nhóm | Chủ nhóm, quản trị nhóm |
| `COMPANY` | Mọi nhân viên của công ty | Người có `EVENT_COMPANY_MANAGE` (ADMIN, HR) hoặc người tạo |

## Quy tắc nghiệp vụ

1. Giờ kết thúc sau giờ bắt đầu, một buổi không dài quá 31 ngày, không tạo sự kiện bắt đầu trong quá khứ.
2. Lặp lại dùng tập con RRULE: `FREQ=DAILY|WEEKLY|MONTHLY`, `INTERVAL` (1–99), và **một trong**
   `COUNT` (1–500) hoặc `UNTIL=yyyyMMdd` (tối đa 2 năm). Buổi được tính theo múi giờ công ty, buổi thứ i luôn
   tính từ buổi đầu nên lặp theo tháng không trôi ngày (31/1 → 28/2 → 31/3).
3. Buổi lặp không lưu thành bản ghi. Huỷ hoặc dời riêng một buổi ghi vào `event_overrides`.
4. Trả lời tham dự (`GOING`/`MAYBE`/`DECLINED`) theo từng buổi, khoá theo `occurrence_key` = giờ bắt đầu gốc,
   nên dời giờ một buổi không làm mất câu trả lời. Không trả lời được buổi đã kết thúc hoặc đã huỷ.
5. `maxAttendees`: buổi đủ người thì "Tham dự" bị từ chối (409). Có advisory lock theo buổi để hai người bấm cùng lúc không vượt giới hạn.
6. Nhận "Tham dự" khi đã có buổi khác cũng "Tham dự" trùng giờ: vẫn lưu, trả về `conflicts` để giao diện cảnh báo.
7. Sửa giờ bắt đầu/kết thúc hoặc quy tắc lặp: xoá mọi ngoại lệ và trả lời tham dự từ hiện tại trở đi (giờ gốc đã đổi).
8. Nhắc lịch: `reminderMinutes` (0–10080). Job chạy mỗi phút, gửi `EVENT_REMINDER` cho người trả lời
   `GOING`/`MAYBE` khi giờ nhắc nằm trong 10 phút vừa qua. idempotencyKey `event:reminder:{event}:{buổi}:{user}` nên chạy lại không gửi trùng.
9. Điểm danh: chỉ người quản lý sự kiện, từ 30 phút trước giờ bắt đầu.
   Điểm danh được cả người chưa trả lời trước (ghi nhận là `GOING` + có mặt), miễn là người đó thuộc đối tượng của sự kiện; người ngoài → 400.
10. Nhóm bị xoá (`GroupDeleted`) → huỷ mọi sự kiện của nhóm. Thành viên rời nhóm (`GroupMembershipChanged`, `role = null`)
    → xoá trả lời tham dự từ lúc rời và lời mời của người đó.

## Quyền (`EventPermissions`)

| Mã | Ý nghĩa | Role mặc định |
|---|---|---|
| `EVENT_READ` | Xem lịch, trả lời tham dự, quản lý sự kiện của nhóm mình phụ trách | ADMIN, HR, MANAGER, EMPLOYEE |
| `EVENT_COMPANY_MANAGE` | Tạo/quản lý sự kiện toàn công ty | ADMIN, HR |

Chạy `./crew upgrade` sau khi thêm quyền.

## Thông báo (template seed ở `notification/db/migration/V69__seed_event_templates.sql`)

| Template | Khi nào | Người nhận |
|---|---|---|
| `EVENT_CREATED` | Tạo sự kiện `GROUP`/`INVITED` | Thành viên nhóm / người được mời (trừ người tạo) |
| `EVENT_CANCELLED` | Huỷ cả chuỗi hoặc một buổi | Người đã trả lời `GOING`/`MAYBE` |
| `EVENT_RESCHEDULED` | Dời một buổi | Người đã trả lời `GOING`/`MAYBE` buổi đó |
| `EVENT_REMINDER` | Trước giờ bắt đầu `reminderMinutes` phút | Người trả lời `GOING`/`MAYBE` |

## Database (`db/migration/V68__create_calendar_events.sql`)

| Bảng | Vai trò |
|---|---|
| `calendar_events` | Sự kiện / chuỗi lặp; check `(audience = 'COMPANY') = (group_id IS NULL)` |
| `event_invitees` | Người được mời, unique `(event_id, employee_id)` |
| `event_rsvps` | Trả lời và điểm danh theo buổi, unique `(event_id, occurrence_key, employee_id)` |
| `event_overrides` | Huỷ/dời riêng một buổi, unique `(event_id, original_start)` |

## REST API

Base: `/api/events/tenants/{tenantId}` — mọi endpoint cần `EVENT_READ`; quyền quản lý kiểm tra trong service.

| Method | Path | Mô tả |
|---|---|---|
| GET | `/calendar?from=&to=` | Lịch của tôi (ISO instant, tối đa 92 ngày) → `OccurrenceView[]` |
| GET | `/groups/{groupId}/calendar?from=&to=` | Lịch của nhóm (chỉ thành viên) |
| POST | `/events` | Tạo `{title, description?, type, audience, groupId?, startAt, endAt, location?, onlineLink?, recurrenceRule?, maxAttendees?, reminderMinutes?, inviteeIds?}` → 201 |
| GET | `/events/{eventId}` | Chi tiết `EventView` |
| PUT | `/events/{eventId}` | Sửa cả chuỗi (giữ nguyên `audience`, `groupId`) |
| DELETE | `/events/{eventId}` | Huỷ cả chuỗi → 204 |
| PUT | `/events/{eventId}/occurrences` | `{originalStart, cancelled, newStart?, newEnd?}` huỷ/dời một buổi → 204 |
| PUT | `/events/{eventId}/rsvp` | `{occurrenceKey, status}` → `{status, conflicts}` |
| GET | `/events/{eventId}/attendees?occurrence=` | Danh sách trả lời của một buổi |
| PUT | `/events/{eventId}/attendance` | `{occurrenceKey, employeeId, present}` điểm danh |

`GET .../attendees` trả `{employeeId, code, fullName, status, checkedIn}`; `code` (mã nhân viên) dùng khi frontend xuất danh sách CSV.

Mã lỗi: 400 dữ liệu sai, 401 thiếu token, 403 không thuộc đối tượng / không có quyền quản lý, 404 không thấy sự kiện hoặc buổi, 409 đã huỷ / đủ người / đã kết thúc.

## Đồ thị Neo4j

Module này không ghi Neo4j. Mọi thao tác làm đổi trạng thái hoặc người tham dự (tạo, sửa, huỷ, trả lời, điểm danh,
huỷ theo nhóm, rời nhóm) phát `CalendarEventChanged(tenantId, eventId, occurredAt)`; module `graph` đọc lại trạng thái qua
`EventGraphQuery` và dựng `(:Employee)-[:ATTENDS {going, checkedIn}]->(:Event)`, `(:Group)-[:HOSTS]->(:Event)`.

| Kiểu | Tên | Dùng cho |
|---|---|---|
| Event | `CalendarEventChanged` | Tín hiệu "sự kiện này đã đổi", chỉ mang khoá |
| Service | `EventGraphQuery` | `state(tenantId, eventId)`, `snapshot(tenantId)`: số buổi nhận tham dự / có mặt của từng người, không có tiêu đề hay mô tả |
| Interface | `EventCalendarQuery` | `upcomingUnanswered(tenantId, employeeId, from, to)`: buổi gần nhất chưa trả lời của mỗi sự kiện người này xem được (cài đặt ở `internal.EventCalendarQueryAdapter`, dùng chung hàm dựng lịch) |

Gợi ý sự kiện và người hay cùng tham dự (EVT-09) nằm ở module `graph`: `GET /api/graph/tenants/{t}/me/event-suggestions`, `/me/co-attendees`.

## Test

```bash
./mvnw -Dtest=RecurrenceTest,EventIntegrationTest test
```

`RecurrenceTest` (unit, không cần Docker) kiểm tra tính buổi lặp. `EventIntegrationTest` kiểm tra quyền theo đối tượng,
giới hạn chỗ, buổi lặp huỷ/dời riêng, cảnh báo trùng lịch, phản ứng với xoá nhóm/rời nhóm, nhắc lịch gửi đúng một lần,
điểm danh, và các lỗi 400/401/403/404/409.
