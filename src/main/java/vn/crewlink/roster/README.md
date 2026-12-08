# Module: Roster (`vn.crewlink.roster`)

## I. Bối cảnh nghiệp vụ
Nguồn dữ liệu **gốc (PostgreSQL)** cho bài toán "người thay ca & chuỗi đổi ca vòng" (issue #58). Module `graph` truy vấn
trực tiếp dữ liệu này (không có read model riêng) để gợi ý thay ca và tìm vòng đổi ca.

- **Skill**: kỹ năng trong công ty (`code` duy nhất theo tenant).
- **ProductionLine** (dây chuyền): tập kỹ năng bắt buộc `skillId → minLevel (1..5)`.
- **EmployeeSkillProfile**: kỹ năng và cấp độ (1..5) hiện có của nhân viên. `PUT` thay thế cả tập.
- **RosterSlot** (ô ca): dây chuyền + ngày + `startAt`/`endAt` (≤ 16 giờ) + tập nhân viên được xếp.
- **SwapWant**: nhân viên muốn **nhận** ô ca của người khác (không được là thành viên ô ca đó; mỗi cặp nhân viên-ô ca một lần).

Mọi nhân viên/kỹ năng/dây chuyền/ô ca phải cùng tenant với path `{tenantId}` (khác tenant → 403/404).

## II. Public API (package gốc)
Module không phát domain event (trước đây có `SkillChanged`, `LineChanged`, `EmployeeSkillsChanged`, `ShiftSlotChanged`, `SwapWantChanged` cho read model đồ thị; đã gỡ).
`RosterQuery` là API đọc cho module khác (kỹ năng, dự báo thiếu người, yêu cầu vị trí); module `graph` truy vấn thẳng bảng roster cho gợi ý thay ca và vòng đổi ca.
`RosterPermissions` (`ROSTER_READ`, `ROSTER_CONFIGURE`, `ROSTER_SWAP`) và `RosterSettings` là khai báo công khai.

### Settings (tenant)
- `roster.ot.monthly_cap_hours` (mặc định 40): trần giờ làm thêm/tháng khi gợi ý người thay.
- `roster.min_rest_hours` (mặc định 12): nghỉ tối thiểu giữa hai ca.

## III. Database (migration `V53__create_roster.sql`)
`roster_skills`, `roster_lines`, `roster_line_requirements`, `roster_employee_skill_profiles`, `roster_employee_skills`,
`roster_slots` (CHECK `end_at > start_at` và ≤ 16 giờ), `roster_slot_members`, `roster_swap_wants` (UNIQUE `employee_id, slot_id`).

## IV. REST API (`/api/roster/tenants/{tenantId}`)
| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| POST | `/skills` | ROSTER_CONFIGURE | `{code, name}` → 201; trùng code → 409 |
| GET | `/skills` | ROSTER_READ | |
| POST | `/lines` | ROSTER_CONFIGURE | `{code, name, requirements:[{skillId,minLevel}]}` |
| GET | `/lines` | ROSTER_READ | |
| PUT | `/employees/{employeeId}/skills` | ROSTER_CONFIGURE | `{levels:{skillId:level}}` thay cả tập |
| POST | `/slots` | ROSTER_CONFIGURE | `{lineId, workDate, startAt, endAt, memberIds, minMembers?}` (`minMembers` 0–100, 0 = chưa đặt số người tối thiểu) |
| PUT | `/slots/{slotId}/members` | ROSTER_CONFIGURE | `{memberIds}` thay cả tập |
| PUT | `/slots/{slotId}/min-members` | ROSTER_CONFIGURE | `{minMembers}` đặt số người tối thiểu của ô ca (migration `V61`) |
| GET | `/slots?from&to` | ROSTER_READ | tối đa 63 ngày |
| POST | `/swap-wants` | ROSTER_SWAP | `{employeeId, slotId}`; quản lý công ty hoặc chính nhân viên (SELF) |
| DELETE | `/swap-wants/{id}` | ROSTER_SWAP | rút nguyện vọng → 204 |
| POST | `/swap-cycles/proposals` | ROSTER_SWAP | `{proposerEmployeeId, steps:[{employeeId,givesSlotId,receivesSlotId}], expiryHours?}`; 2–4 người |
| GET | `/swap-cycles/proposals[/{id}]` | ROSTER_READ | xem người tham gia, ca nhường/nhận, trạng thái, thời hạn và lý do; danh sách nhận `?employeeId=` để chỉ lấy đề xuất người đó tham gia (chính nhân viên hoặc quản lý công ty) |
| POST | `/swap-cycles/proposals/{id}/responses` | ROSTER_SWAP | `{employeeId, decision: ACCEPT\|REJECT, reason?}` |
| POST | `/swap-cycles/proposals/{id}/cancel?employeeId=...` | ROSTER_SWAP | người đề xuất huỷ |

Mọi thay đổi ghi audit (`ROSTER_*`).

Đề xuất bắt đầu ở `PROPOSED`, hết hạn thành `EXPIRED`; từ chối thành `REJECTED`; chỉ khi tất cả người tham gia đồng ý mới giao dịch nguyên tử thành viên các ô ca và thành `ACCEPTED`. Trước khi ghi, module `graph` xác minh kỹ năng, trùng ca, nghỉ tối thiểu và trần OT trên dữ liệu Postgres; chuỗi không hợp lệ bị từ chối (409).

## V. Truy vấn gợi ý
Gợi ý người thay ca, vòng đổi ca, điểm đơn lẻ kỹ năng và đào tạo chéo chạy SQL/đồ thị trong bộ nhớ ở module `graph` trên các bảng `roster_*` (xem [Graph](../graph/README.md)).

## VI. Kiểm thử
`RosterGraphIntegrationTest` (package `vn.crewlink.graph`) đi qua REST roster → truy vấn gợi ý:
`./mvnw test -Dtest=RosterGraphIntegrationTest`.

## Kỹ năng tối thiểu theo vị trí

`V62__roster_position_requirements.sql`. `GET/PUT /api/roster/tenants/{t}/positions/{positionId}/requirements`: HR khai báo cấp kỹ năng tối thiểu để đảm nhiệm một vị trí (PUT thay toàn bộ, `{minLevels: {skillId: 1..5}}`, rỗng = bỏ yêu cầu). Chỉ lưu `position_id`, không khóa ngoại sang bảng `positions` của module employee; vị trí được kiểm tra thuộc công ty qua `EmployeeQuery.position`. `GET /employees/{id}/skills` đọc cấp kỹ năng hiện tại (nhân viên xem được của chính mình). `RosterQuery.skillLevels/positionRequirements` cho module graph.
