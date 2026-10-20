# Module Notification — Thiết kế nghiệp vụ & ERD (Phase 1)

> **Mục đích tài liệu:** spec đã chốt cho vòng build module notification.
> Producer nghiệp vụ nằm ở mục 11, ngoài vòng này.
>
> **Ngày tạo:** 2026-10-03  
> **Trạng thái tổng thể tài liệu:** 🟢 đã chốt — ECC được plan → test → implement → review → verify → remember → improve theo mục 9. Mục 11 vẫn ⚪.

---

## Chú giải trạng thái đầu mục

Mỗi mục lớn mang một trạng thái để team review độc lập:

| Icon | Trạng thái | Ý nghĩa |
|:---:|---|---|
| 🔴 | Mới tạo | Đề xuất lần đầu, chưa review |
| 🟡 | Đang review | Đã thảo luận nhưng **chưa chốt** |
| 🟢 | Đã chốt | Approved — được phép triển khai theo mục này |
| ⚪ | Ngoài phạm vi / hoãn | Không làm ở phase hiện tại; giữ để tránh scope creep |

> Khi review: đổi icon đầu mục (ví dụ `## 🔴` → `## 🟡` → `## 🟢`).  
> Vòng build này đi khi mục 2, 3, 4, 5, 7, 8, 9 đều 🟢. Mục 11 không nằm trong vòng.

---

## 1. 🟢 Bối cảnh & mục tiêu Phase 1

> **ĐÃ CHỐT (2026-10-03):** charter sản phẩm Phase 1 bên dưới.
> Không mở lại D0 / D1 / D2 / D3 / D4′ / D5 / D6 / D7 / D8 / D9 / D10 / D11 / D12 / D13 / D14.

### Vấn đề (đã đối chiếu code)
Các module nghiệp vụ (Employee, Contract, Attendance, Leave, Workflow…) cần báo
cho user theo nhiều kênh mà **không** import Firebase SDK và **không** đọc
schema notification.

Hiện chỉ có hai setting user trong `PlatformSettings`, mặc định `true`:

- `notification.email.enabled`
- `notification.push.enabled`

Chưa có khóa IN_APP, chưa có module `vn.crewlink.notification`, chưa có pipeline
gửi. Hai key này là placeholder; Phase 1 bỏ chúng sau khi copy sang
`notification_preference` (D5). `docs/backend-reference.md` (rà soát 30/09/2026) ghi đợt core đó không
triển khai notification. Contract chỉ lưu `contract_expiry_alerts` và trả
`GET /expiry-alerts` — cảnh báo trong hệ thống, không gửi mail.

### Mục tiêu Phase 1
1. **Cửa gọi.** Producer gọi `platform.NotificationService` (D0/D2).
   Implementation nằm module `vn.crewlink.notification` (D1).
2. **Ba kênh sản phẩm:** `IN_APP`, `MAIL`, `PUSH`. Cả ba đều trong phase;
   không hoãn MAIL.
   - **IN_APP:** inbox là `notification_history`, React poll REST. Sau khi ghi history, dispatcher gửi FCM **data message** (`historyId`, `path`) tới `fcm_tokens` để tab đang mở refetch. Không có collection inbox trên Firestore. `push_enabled=false` không tắt tín hiệu này.
   - **PUSH:** FCM qua Firebase Admin SDK.
   - **MAIL:** Firebase Extension Trigger Email (D3). Monolith không gọi
     SMTP/SendGrid trực tiếp.
3. **Ranh giới dữ liệu** (hướng D4′):
   - **Postgres là SoT** của preference user (Phase 1), static template,
     `notification_message`, `notification_history`.
   - `notification_message` ghi **khi nhận lệnh** (`PENDING`), rồi đổi status.
     Không chờ Firebase success mới insert. `FAILED` / `DEAD` / `SKIPPED` ở lại bảng này.
   - `notification_history` chỉ insert khi gửi **thành công**. Cùng transaction ngắn
     đó **xóa cứng** dòng message (D9). Không soft-delete, không giữ status `SUCCESS`.
   - **Firebase là SoT** của provider transaction log (request/response,
     attempt). Không có bảng `notification_provider_log` hay
     `notification_delivery` trên Postgres.
   - **Bật/tắt kênh (D5):** chỉ đọc `notification_preference`. Không đọc
     `PlatformSettings` trên đường gửi. Không có dòng preference = cả ba kênh
     bật. `user.theme` / `user.locale` ở lại platform.
4. **Retry cơ bản** theo status của message nằm trong phase. Nội dung đi từ
   static template + params (D6). Command không có `title` / `body`. Câu tự do
   là param của một template có sẵn (vd. `ADMIN_NOTICE`).

### Ngoài phạm vi Phase 1 ⚪
- SMS / Zalo / Voice
- Rich template builder UI, i18n template marketplace
- Digest / batch schedule nâng cao (ngoài retry cơ bản ở mục tiêu 4)
- Scope enforcement theo org_unit / work_site trên từng notification
- WebSocket và SSE. Danh sách chuông là REST poll. FCM data message chỉ báo tab đang mở refetch (D11)
- Ghi nghiệp vụ notification vào Neo4j
- Coi Firestore / Firebase là SoT của preference, template, message, history
- Deep-link native: custom scheme, universal link, tên màn mobile. Phase 1 chỉ path web (D10)

---

## 2. 🟢 Ranh giới module & đặt Interface

> **ĐÃ CHỐT (2026-10-03):**
> - **D0/D2:** Public interface `NotificationService` (+ command/DTO) tại
>   `vn.crewlink.platform`, pattern `SettingService`; Spring inject impl.
> - **D1:** Implementation thuộc module riêng **`vn.crewlink.notification`**,
>   không đặt trong `platform.internal`.

### Kiến trúc (đã chốt D0 + D1)

```text
vn.crewlink.platform
  └── NotificationService          ← PUBLIC INTERFACE (SPI) — ĐÃ CHỐT
  └── NotificationCommand / DTOs   ← record công khai, không entity JPA

vn.crewlink.notification           ← MODULE MỚI (Spring Modulith) — ĐÃ CHỐT (D1)
  ├── package-info (depends: platform)
  └── internal/                    ← không listener domain event Phase 1 (D8)
      ├── api/                     ← REST inbox / history / preference
      ├── template/                ← render static template
      ├── firebase/                ← dispatcher + FCM/mail + tx log (Firebase)
      └── persistence/             ← preference, template, message, history
```

### Vì sao Interface nằm ở `platform` — 🟢 đã chốt
Giống `SettingService`: module nghiệp vụ chỉ được phụ thuộc `platform`, không
import `notification.internal`. `platform` **không** phụ thuộc ngược module
notification — implementation được Spring inject qua bean của interface.

### Vì sao tách module `notification` — 🟢 đã chốt (D1)
- Charter `platform` (`package-info`: hạ tầng, settings, upgrade; `allowedDependencies = {}`)
  — push/email/inbox/retry là **năng lực sản phẩm**, không phải shared kernel.
- Precedent cross-cutting đã tách module: `audit` (`AuditTrail`), `storage`
  (`StorageService`), `workflow` (`ApprovalGateway`), `integration` (webhook
  delivery + retry). Notification cùng nhóm này.
- Migration/colocate theo module (`vn/crewlink/notification/db/migration`).
- Tránh gắn Firebase/SMTP SDK vào mọi consumer qua `platform`.
- **Không** triển khai impl trong `platform.internal`.

### Precedent kỹ thuật gần nhất trong repo

| Mẫu sẵn có | Áp dụng cho Notification |
|---|---|
| `AuditTrail` — sync enqueue trong cùng TX nghiệp vụ | Lối A: `notify(...)` ghi message rồi commit |
| `integration` webhook — persist delivery + retry outbound sau commit | Dispatcher PUSH/MAIL; **log transaction nằm ở Firebase**, không mirror vào Postgres |
| Modulith outbox (`event_publication`, ADR-006) | Gọi Firebase **sau commit**, listener idempotent |
| `contract_expiry_alerts` — cảnh báo in-app, chưa gửi mail | Lối đã chốt là job gọi `notify` (D8). Gắn vào `scanExpiry` để phase sau (mục 11) |

### Luồng gọi chéo module — 🟢 đã chốt D8: lối A

Phase 1 producer gọi `NotificationService.notify` trong use-case của chính nó (cùng kiểu `AuditTrail.record`). Không có `@ApplicationModuleListener` trong module notification.

| Lối | Phase 1 |
|---|---|
| **A. Sync API** `notify(...)` | **Chốt.** Ghi message trong transaction của producer; Firebase vẫn sau commit qua outbox |
| **B. Listener** trên domain event | Ngoài Phase 1. Kể cả event đã có (`ApprovalFinished`, `SignatureFinished`) cũng không bắt notification nghe |

Hết hạn hợp đồng, khi làm mục 11: `ContractService.scanExpiry` gọi `notify` sau khi lưu alert. Không thêm event `ContractExpiryDue` chỉ để có listener. Vòng build module chưa sửa job này.

---

## 3. 🟢 Nghiệp vụ Phase 1 — Workflow

### 3.1. Happy path gửi thông báo

#### 3.1.1. Mục đích nghiệp vụ
Khi một sự kiện nghiệp vụ xảy ra (hết hạn hợp đồng, điều động, duyệt nghỉ…),
module nguồn **không** tự gửi mail/push. Nó chỉ gọi
`platform.NotificationService.notify(...)` với **mã template + tham số + người
nhận**. Module notification chịu trách nhiệm: render nội dung, lọc kênh theo
preference, ghi bản ghi đang xử lý, đẩy sang Firebase, rồi cập nhật kết quả
vào Postgres (message + history khi thành công).

#### 3.1.2. Các bên tham gia

| Bên | Vai trò nghiệp vụ |
|---|---|
| **Producer** | Module nghiệp vụ (employee, contract, leave…). Chỉ biết *cần báo ai, về việc gì* — không biết Firebase. |
| **NotificationService** (platform) | Cửa gọi chuẩn đã chốt (D0). Hợp đồng API ổn định cho mọi producer. |
| **notification.internal** | Thực thi: template, preference, ghi message, gọi Firebase, cập nhật history. |
| **PostgreSQL** | SoT preference / template / message / history. |
| **Firebase** | MAIL (`mail`), PUSH banner và tín hiệu IN_APP (FCM data → `fcm_tokens`, log `notification_tx_logs`) |
| **User** | Người nhận: thấy IN_APP trên app, mail trong hộp thư, push trên thiết bị. |

#### 3.1.3. Đầu vào / đầu ra mong đợi

**Đầu vào (từ Producer)** — xem sketch mục 4:

| Trường | Ý nghĩa nghiệp vụ |
|---|---|
| `tenantId` | Phạm vi công ty / khách hàng |
| `recipientUserId` | Một `users.id` (D7). Nhiều người = nhiều lần gọi. Notification không expand group |
| `templateCode` | Loại thông báo cố định (vd. `CONTRACT_EXPIRY`) |
| `params` | Biến điền vào template (tên NV, ngày hết hạn…) |
| `data` | Deep-link web (D10). `null` = không điều hướng. Có thì bắt buộc key `path`: path tương đối bắt đầu bằng `/`, không host, không scheme |
| `channels` | null = `channel_default` của template. Có giá trị = thay default đó, không cộng thêm. Rồi giao với preference (D5) |
| `idempotencyKey` | Tránh gửi trùng khi retry nghiệp vụ cùng một sự kiện |
| `scheduledAt` | null = gửi ngay; có giá trị = lên lịch |

**Đầu ra:**

| Kết quả | Ý nghĩa |
|---|---|
| `messageId` (UUID) | Id dòng đang xử lý. Sau success, dòng message mất; id này nằm ở `history.message_id` |
| Row `notification_history` | Đã giao thành công. Message gốc đã xóa (D9) |
| Message `FAILED` / `DEAD` | Gửi thất bại; dòng message còn, không có history |
| Message `SKIPPED` | Không gửi vì user tắt hết kênh hợp lệ; dòng message còn |

#### 3.1.4. Sequence (tổng quan)

```mermaid
sequenceDiagram
    autonumber
    participant Producer as Module nghiệp vụ<br/>(employee/contract/…)
    participant Port as platform.NotificationService
    participant Noti as notification.internal
    participant Pref as PG preference<br/>(USER)
    participant Tpl as PG notification_template
    participant PG as PostgreSQL
    participant FB as Firebase<br/>(tx log + FCM/mail)
    participant User as User (App / Mail)

    Producer->>Port: notify(templateCode, params, recipient…)
    Port->>Noti: (implementation)
    Noti->>Tpl: load static template
    Noti->>Pref: kênh bật theo user
    Noti->>PG: INSERT notification_message<br/>(status=PENDING, rendered payload)
    Noti->>FB: MAIL / PUSH banner / FCM data IN_APP
    FB-->>Noti: response success / fail

    alt Firebase success
        Noti->>PG: INSERT notification_history
        Noti->>PG: DELETE notification_message
        FB-->>User: Push / Mail
    else Firebase fail
        Noti->>PG: UPDATE notification_message.status=FAILED
        Note over FB: Chi tiết lỗi giữ ở Firebase log layer<br/>(không ghi provider_log vào Postgres)
    end
```

#### 3.1.5. Chi tiết từng bước nghiệp vụ

**Bước 1 — Producer phát sinh nhu cầu báo tin**  
Ví dụ: job cảnh báo hợp đồng sắp hết hạn, hoặc user HR duyệt nghỉ phép.
Producer **không** build HTML mail hay gọi FCM. Nó gọi:

`notify(tenantId, recipientUserId, "CONTRACT_EXPIRY", { employeeName, dueOn }, …)`

trong transaction nghiệp vụ của chính nó (D8). Gửi Firebase nằm sau commit.
Nếu có `idempotencyKey` (vd. `contract:{id}:expiry:{dueOn}`), lần gọi trùng
sẽ không tạo message thứ hai.

**Bước 2 — Vào cổng `NotificationService`**  
Spring inject implementation thuộc module notification. Producer chỉ phụ thuộc
API platform (đã chốt D0). Mọi validation API (thiếu templateCode, thiếu
recipient…) fail nhanh → lỗi nghiệp vụ/400, **chưa** ghi message, **chưa** gọi
Firebase.

**Bước 3 — Load static template (D6 đã chốt)**  
`templateCode` bắt buộc. Command không mang title, body, hay locale.
Notification đọc `user.locale` của `recipientUserId` qua `SettingService`
(`vi` hoặc `en`, mặc định `vi`). Tra `notification_template` active theo
`(tenant hoặc system, templateCode, locale đó)`. Không có bản đúng locale thì
dùng bản `vi`. Không có bản `vi` active thì từ chối, chưa ghi message.

| Kết quả | Xử lý |
|---|---|
| Tìm thấy bản đúng locale + `active` | Lấy `title_template`, `body_template`, `channel_default`, `data_schema` |
| Không có bản locale đó | Dùng bản `vi` active |
| Không có bản `vi` active | Từ chối notify — không đoán nội dung |
| `params` thiếu field bắt buộc theo `data_schema` | Từ chối — tránh gửi thông báo cụt chữ |

Render → một `title` và một `body` cho cả ba kênh. `data` không
thay nội dung template. Nếu có `data`, chỉ nhận `path` web (D10); path sai thì
từ chối notify, chưa ghi message.

**Bước 4 — Áp preference user (D5, D12, D13 đã chốt)**  
Đọc `notification_preference` với `subject_type = USER`. Không gọi `SettingService`.
Không có dòng cho user = cả ba cờ bật. Phase 1 không merge group, role, hay phòng ban.

```text
ứng viên = channels của caller, hoặc channel_default của template khi channels = null
kết quả  = ứng viên ∩ kênh user đang bật
```

`channels` khác null **thay** default của template, không hợp thêm. Preference
chỉ gạt kênh user tắt; không kéo lại kênh nằm ngoài tập ứng viên. Nghiệp vụ chỉ
cần mail thì template (hoặc caller) đưa mỗi `MAIL` — push/in-app đang bật cũng
không được gửi.

| Preference | Ảnh hưởng |
|---|---|
| `in_app_enabled=false` | Bỏ IN_APP nếu kênh đó có trong ứng viên |
| `mail_enabled=false` | Bỏ MAIL nếu có trong ứng viên |
| `push_enabled=false` | Bỏ PUSH nếu có trong ứng viên |

- Còn ≥1 kênh → ghi message `PENDING` với đúng tập đã giao. Inbox REST chỉ liệt kê message có `IN_APP` trong `channels`.
- Giao rỗng → insert message `SKIPPED`, không gọi Firebase, không tạo history. User không muốn nhận kênh nghiệp vụ đã chọn; không đổ sang kênh khác.

**Bước 5 — Ghi `notification_message` (PENDING)**  
Postgres lưu bản ghi “đang chờ/đang xử lý”:

- Người nhận, template đã dùng, title/body đã render, `data`, `channels` đã lọc  
- `status = PENDING` (sắp chuyển `SENDING` khi worker/dispatcher nhận)  
- `idempotency_key`, `scheduled_at` nếu có  

Ý nghĩa nghiệp vụ: **hàng đợi gửi**. User chưa thấy trong chuông. Inbox IN_APP chỉ hiện sau khi dòng này được chuyển sang history (D9).

> Gọi mạng Firebase **không** nằm trong cùng DB transaction dài với bước ghi
> message (tránh giữ lock khi chờ FCM). Sau commit → outbox/dispatcher (mục 7).

**Bước 6 — Đưa sang Firebase (gửi + log)**  
Dispatcher đổi status → `SENDING`, gọi Firebase theo từng kênh còn lại:

| Kênh | Việc làm | User nhận thế nào |
|---|---|---|
| **IN_APP** | Sau khi có history: FCM data message (`historyId`, `path`) tới `fcm_tokens`. Không ghi collection inbox. Tab mở: `onMessage` rồi `GET /api/notifications/me`. Không token hoặc tab đóng: chuông thấy ở lần poll sau | List trong web |
| **MAIL** | Ghi doc `mail`; Extension ghi `delivery` trên cùng doc | Hộp thư |
| **PUSH** | FCM notification (banner) tới `fcm_tokens`; log `notification_tx_logs` | Banner trình duyệt |

Mỗi lần gọi provider được **log transaction trên Firebase** (request/response,
message id, lỗi). Postgres **không** lưu bảng provider_log.

**Bước 7a — Firebase success (D9 đã chốt)**  
Khi response được coi là thành công (rule kênh: mục 3.1.6), một transaction ngắn:

1. `INSERT notification_history` — snapshot đã xử lý: title/body/data,
   `channels_result` (ref từng kênh), `processed_at`, `idempotency_key`,
   `message_id` (id dòng sắp xóa, không FK). `read_at` null.
2. `DELETE notification_message` — xóa cứng. Không soft-delete, không để lại status `SUCCESS`.

Inbox IN_APP và mark-read đọc history. Ngay sau commit history, nếu kênh có IN_APP, dispatcher gửi FCM data message (`historyId`, `path` từ `data`) tới mọi token của user. Ghi một doc `notification_tx_logs` cho lần gửi này. Gửi tín hiệu lỗi hoặc không có token thì history vẫn giữ, không kéo message về `FAILED`. `push_enabled=false` chỉ tắt banner PUSH, không tắt data message của IN_APP.

**Bước 7b — MAIL lỗi (D14)**  
1. `UPDATE notification_message` → `FAILED` (hoặc `DEAD` nếu hết retry)  
2. **Không** insert `notification_history`  
3. Chi tiết lỗi nằm ở document `mail` / tx log Firebase  
4. Lần ghi đầu đi ngay. Lỗi thì chờ **2s**, **30s**, rồi **60s**, mỗi mốc một lần thử lại. Id document `mail` = id message. Lần thử sau chờ 60 giây vẫn lỗi → `DEAD`. `next_attempt_at` giữ mốc chờ. `scheduled_at` không bị ghi đè.  

PUSH lỗi hoặc không có token không đi vào bước này. Producer không tự retry `notify` nếu đã có `idempotencyKey`; worker notification retry kỹ thuật.

#### 3.1.6. Thành công / thất bại khi gửi nhiều kênh — 🟢 đã chốt D14

**A cho IN_APP và MAIL. PUSH là best-effort.**

Tập phải xong = kênh còn lại sau preference, gồm IN_APP và MAIL nếu chúng có trong tập. Cả hai xong thì insert history và xóa message (D9). MAIL trong tập mà lỗi ghi document `mail` → message `FAILED`, chưa có history, retry cả lần gửi.

| Kênh | Coi là xong | Khi lỗi |
|---|---|---|
| **IN_APP** | Ghi được history | Chưa ghi history. Data message FCM không tính vào luật này |
| **MAIL** | Document `mail` đã tạo. `delivery.state` là log extension, không giữ message chờ SMTP | `FAILED`, retry, chưa chuông |
| **PUSH** | Không chặn lần gửi | Không token → `SKIPPED_NO_TOKEN` trong `channels_result`. FCM từ chối token → ghi lỗi kênh đó. History và mail vẫn ghi |

B và C (một kênh chính cố định) không dùng. Mẫu chỉ có MAIL thì tập phải xong là MAIL. Mẫu không có MAIL thì IN_APP một mình là đủ.

#### 3.1.7. Ví dụ minh họa end-to-end

Ví dụ này không thuộc vòng build module. Gắn `scanExpiry` và seed `CONTRACT_EXPIRY` nằm ở mục 11.

**Bối cảnh:** Hợp đồng NV Nguyễn Văn A hết hạn 2026-11-01. Job contract chạy
06:00, cần báo A. Nếu còn người khác (quản lý, HR), contract tự resolve từng
`users.id` và gọi `notify` thêm một lần cho mỗi người — key kèm user đó (D7).

1. Contract gọi `notify(templateCode=CONTRACT_EXPIRY, params={name, dueOn}, recipient=A, idempotencyKey=contract:…:2026-11-01)`.  
2. Template hệ thống: tiêu đề `"Hợp đồng sắp hết hạn"`, body có `${name}` / `${dueOn}` → render tiếng Việt.  
3. Preference của A: IN_APP ✓, MAIL ✓, PUSH ✗ → chỉ gửi IN_APP + MAIL.  
4. Insert message `PENDING` với 2 kênh.  
5. MAIL ghi doc `mail`. Không gửi banner PUSH vì preference tắt kênh đó.  
6. MAIL OK → insert 1 row history, xóa message.  
7. Vì có IN_APP, gửi FCM data message (`historyId`, `path`) tới `fcm_tokens`.  
8. Tab đang mở nhận `onMessage` và refetch chuông. Tab đóng thì lần poll sau vẫn thấy history. A nhận email.

Nếu MAIL lỗi lần ghi doc: chờ 2s, 30s, rồi 60s, mỗi lần thử lại một lần. Lần sau chờ 60 giây vẫn lỗi → `DEAD`, không history. PUSH không token hoặc FCM lỗi không vào nhánh này (D14).

#### 3.1.8. Việc **không** làm trong luồng này

- Producer không import Firebase SDK / không đọc `notification.internal`.  
- Không ghi `notification_provider_log` vào PostgreSQL.  
- Không coi Neo4j / Firestore là SoT cho preference/template/message.  
- Không gửi SMS/Zalo (ngoài Phase 1).  
- Không đánh dấu đã đọc giúp user — `read_at` nằm trên history, do user thao tác IN_APP (mục 3.4, D9).

### 3.2. State machine trên `notification_message`

```mermaid
stateDiagram-v2
    [*] --> PENDING: insert message
    PENDING --> SKIPPED: user tắt hết kênh
    PENDING --> SENDING: đưa sang Firebase
    SENDING --> [*]: Firebase OK → insert history, DELETE message
    SENDING --> FAILED: MAIL trong tập mà lỗi ghi doc
    FAILED --> SENDING: chờ 2s, rồi 30s, rồi 60s
    FAILED --> DEAD: hết 3 lần chờ
    SKIPPED --> [*]
    DEAD --> [*]
```

### 3.3. Quy tắc nghiệp vụ (invariant)

| # | Invariant | Phase 1 |
|---|---|---|
| I1 | Một `notification_message` thuộc đúng 1 `tenant_id` + 1 `recipientUserId` (`users.id`). Notification không expand group (D7) | Bắt buộc |
| I2 | Render từ **static template** + params (D6). Không title/body ad-hoc, không override đè template | Bắt buộc |
| I3 | Tôn trọng preference USER trước khi gửi từng kênh. Phase 1 không merge phòng ban (D12) | Bắt buộc |
| I4 | **Không** lưu `notification_provider_log` trên Postgres — transaction/log nằm layer Firebase | Bắt buộc (đã chốt hướng) |
| I5 | Firebase **success** → insert `notification_history` rồi **xóa cứng** `notification_message` trong cùng TX (D9). Không soft-delete | Bắt buộc |
| I6 | Idempotency: key (khi != null) không được tồn tại trên message **hoặc** history | Bắt buộc |
| I7 | Không lưu FCM server key / service account trong bảng nghiệp vụ — chỉ env/secret | Bắt buộc |
| I8 | Postgres SoT cho preference/template/message/history; Firebase SoT cho provider transaction log | Bắt buộc |

### 3.4. Use-case người dùng (IN_APP)

```mermaid
flowchart LR
    A[User mở App] --> B[GET inbox]
    B --> C{Có chưa đọc?}
    C -->|Có| D[Hiển thị badge + list]
    C -->|Không| E[List trống]
    D --> F[POST mark-read / mark-all-read]
    F --> G[history.read_at]
```

REST đã chốt ở mục 8: `/api/notifications/me`. Sơ đồ trên là chuông IN_APP đọc history.

---

## 4. 🟢 Public Interface (sketch — chưa code)

> **ĐÃ CHỐT:** interface + command/DTO public nằm ở `vn.crewlink.platform`.
> Tên `NotificationService`, cùng kiểu `SettingService` (D2).

Đặt tại `vn.crewlink.platform`:

```java
public interface NotificationService {

	/**
	 * Tạo message PENDING và lập lịch giao sau commit.
	 * Trả id message. Sau success, id này là history.message_id.
	 * Không trả trạng thái Firebase. Idempotent theo (tenantId, idempotencyKey) nếu key != null.
	 */
	UUID notify(NotificationCommand command);

	/** Đánh dấu đã đọc trên history (D9 — message success đã xóa). */
	void markRead(UUID tenantId, UUID userId, UUID historyId);

	void markAllRead(UUID tenantId, UUID userId);
}
```

```java
public record NotificationCommand(
		UUID tenantId,
		UUID recipientUserId,        // users.id, đúng một người (D7)
		String templateCode,         // bắt buộc (D6). Locale lấy từ user.locale, không có trên command
		Map<String, String> params,  // bind vào title/body template; câu tự do cũng là param
		Map<String, String> data,    // D10: null hoặc {"path":"/..."} — path web tương đối
		Set<NotificationChannel> channels, // null = theo template + preference
		String idempotencyKey,       // nullable
		Instant scheduledAt          // null = gửi ngay
) {}

public enum NotificationChannel {
	IN_APP,
	MAIL,
	PUSH
}
```

### Điểm đã chốt khi review interface

1. ~~`NotificationResult`~~ — **đã chốt:** `notify` trả `UUID` (id message). Firebase chạy sau commit nên chưa có `channels_result` lúc return. Sau success, id này nằm ở `history.message_id`.
2. ~~Gửi group: expand trong notification~~ — **đã chốt D7:** producer tự tách, mỗi `notify` một user.
3. ~~Override title/body~~ — **đã chốt D6:** không. Template 100%.
4. ~~Đăng ký FCM token~~ — **đã chốt D11:** API CrewLink + Admin SDK ghi `fcm_tokens`. Client không ghi thẳng Firestore.

---

## 5. 🟢 ERD PostgreSQL

> **Đã chỉnh theo review:** Postgres chỉ giữ preference user (Phase 1), static
> template, `notification_message`, và `notification_history`.  
> Log/transaction provider **không** còn bảng Postgres — chuyển hết lên
> layer Firebase.  
> Aggregate root kế thừa `BaseEntity` (UUIDv7, `created_at`, `updated_at`).

### Phân ranh giới dữ liệu

| Layer | Lưu gì | Không lưu |
|---|---|---|
| **PostgreSQL** | preference user, static template, message đang xử lý, history sau success | raw request/response Firebase, retry attempt log chi tiết |
| **Firebase** | Log MAIL (`mail`), log FCM (`notification_tx_logs`) cho banner PUSH và data message IN_APP; token ở `fcm_tokens` | Inbox (history), preference, template, message |

```mermaid
erDiagram
    notification_template ||--o{ notification_message : "render from"
    notification_message ||--o| notification_history : "copy rồi xóa message"
    notification_preference }o--|| tenants : "tenant scope"
    notification_template }o--|| tenants : "tenant scope"
    notification_message }o--|| tenants : "tenant scope"
    notification_history }o--|| tenants : "tenant scope"
    users ||--o{ notification_preference : "subject USER"
    users ||--o{ notification_message : "recipient"

    notification_preference {
        uuid id PK
        uuid tenant_id
        varchar subject_type "USER. Sau này ORG_UNIT, không có GROUP"
        uuid subject_id "user_id. Sau này org_unit_id"
        boolean in_app_enabled
        boolean mail_enabled
        boolean push_enabled
        timestamptz created_at
        timestamptz updated_at
    }

    notification_template {
        uuid id PK
        uuid tenant_id "null = system template"
        varchar code UK "CONTRACT_EXPIRY, ASSIGNMENT_CHANGED…"
        varchar channel_default "IN_APP,MAIL,PUSH bitmask/json"
        varchar title_template
        text body_template
        jsonb data_schema "params bắt buộc"
        varchar locale "vi|en"
        boolean active
        timestamptz created_at
        timestamptz updated_at
    }

    notification_message {
        uuid id PK
        uuid tenant_id
        uuid recipient_user_id
        uuid template_id FK
        varchar template_code
        varchar title "đã render"
        text body "đã render"
        jsonb data "D10: {path} web, hoặc null"
        jsonb channels "IN_APP,MAIL,PUSH đã chọn sau preference"
        varchar status "PENDING|SENDING|FAILED|SKIPPED|DEAD"
        varchar idempotency_key
        jsonb channels_result "mỗi kênh: trạng thái + ref Firestore (D11)"
        int attempt_count
        timestamptz scheduled_at "giờ producer hẹn, không dùng cho backoff"
        timestamptz next_attempt_at "lần ghi mail tiếp theo"
        timestamptz created_at
        timestamptz updated_at
    }

    notification_history {
        uuid id PK
        uuid tenant_id
        uuid message_id "id message đã xóa, không FK"
        uuid recipient_user_id
        varchar template_code
        varchar title
        text body
        jsonb data "cùng schema path web"
        jsonb channels_result "mỗi kênh: trạng thái + ref Firestore (D11)"
        varchar idempotency_key
        varchar status "SUCCESS"
        timestamptz read_at "IN_APP, null = chưa đọc"
        timestamptz processed_at
        timestamptz created_at
    }
```

### Ràng buộc & index

| Constraint / Index | Lý do |
|---|---|
| `UNIQUE (tenant_id, subject_type, subject_id)` trên preference | 1 bộ preference / user. Sau này thêm 1 bộ / org unit |
| `UNIQUE (tenant_id, code, locale)` trên template (tenant null = system) | Static template ổn định |
| `UNIQUE (tenant_id, idempotency_key)` WHERE key IS NOT NULL trên message **và** trên history | Chống double-send sau khi message đã xóa (D9) |
| Index `(recipient_user_id, status, created_at DESC)` trên message | Hàng đợi đang xử lý |
| Index `(recipient_user_id, read_at, processed_at DESC)` trên history | Inbox IN_APP |
| Index `(status, next_attempt_at)` WHERE status IN ('PENDING','FAILED') | Worker retry, không đè `scheduled_at` |

### Ghi chú thiết kế quan trọng

1. **Bỏ `notification_provider_log` / `notification_delivery` khỏi Postgres**  
   Chi tiết attempt, HTTP status, payload provider nằm **Firebase layer**
   (Firestore — D11). Postgres chỉ giữ `status` và `channels_result` (ref từng kênh). Không một cột `firebase_ref` chung.

2. **Success path — đã chốt D9**  
   Firebase OK → cùng TX ngắn: (a) `INSERT notification_history` (kèm `idempotency_key`, `message_id` không FK, `read_at` null)  
   (b) `DELETE` cứng `notification_message`. Không soft-delete, không giữ dòng `SUCCESS`.  
   `FAILED` / `DEAD` / `SKIPPED` không vào history và không bị xóa.

3. **Fail path — đã chốt D14**  
   Lỗi ghi document `mail` → `FAILED` hoặc `DEAD`, không history. Không token hoặc FCM từ chối token chỉ ghi `channels_result` (`SKIPPED_NO_TOKEN` khi không có token). Data message IN_APP lỗi không xóa history. Chi tiết provider nằm trên Firebase.

4. **Preference — đã chốt D5, D12, D13**  
   Phase 1 chỉ dòng `USER` với ba cờ kênh. Không có dòng = ba kênh bật. Không entity group, không dùng role IAM. Không cột `extras`: không quiet hours, không locale trong preference. Locale lấy từ `user.locale`.  
   Sau này, khi có API công khai user → employee → `assignmentAt` → `orgUnitId` và đi lên `parent_id`, preference phòng ban là sàn trên chuỗi đơn vị của điều động hiệu lực: đơn vị hoặc cha tắt kênh thì user không bật lại; user chỉ được tắt thêm. `head_employee_id` và `manager_id` là người nhận (D7), không phải subject preference.  
   Copy một lần `notification.email.enabled` → `mail_enabled`, `notification.push.enabled` → `push_enabled`, `in_app_enabled = true`, rồi gỡ hai key. `./crew upgrade` không xóa dòng DB khi key biến mất khỏi class, nên copy và `DELETE` nằm trong migration Flyway. Tenant lấy từ `users.employee_id` → `employees.tenant_id`. User không có employee thì không tạo dòng preference. Chỉ copy user đã có ít nhất một trong hai key. User sửa kênh qua `PUT /api/notifications/me/preferences`.

5. **Static template — đã chốt D6**  
   `templateCode` bắt buộc. Không cột override title/body trên command.
   Module render rồi mới insert message. Câu không cố định nằm trong `params`
   của một template thật (vd. `ADMIN_NOTICE`: title/body template là `${title}` / `${body}`).
   Seed template hệ thống qua migration/upgrade — không seed user.

6. **Device token — đã chốt D11**  
   Không có bảng token trên Postgres. Firestore collection `fcm_tokens`: `userId`, token, `userAgent`, `updatedAt`. Đăng ký qua API CrewLink (JWT); backend ghi bằng Admin SDK. Client không ghi thẳng Firestore. Dispatcher đọc collection này khi gửi banner PUSH và khi gửi data message IN_APP.

---

## 6. 🟢 Firebase & kênh giao tiếp

> **ĐÃ CHỐT D11 (2026-10-03), bổ sung tín hiệu IN_APP.** Chuông vẫn là history. FCM data message chỉ đánh thức tab đang mở.

### Vai trò Firebase Phase 1

| Trách nhiệm | Chi tiết |
|---|---|
| **IN_APP** | Không có collection inbox. Sau khi ghi history, FCM data message (`historyId`, `path`) tới `fcm_tokens`. React `onMessage` rồi `GET /api/notifications/me`. Không token hoặc gửi lỗi: history vẫn còn, poll sau vẫn thấy. `push_enabled=false` không tắt tín hiệu này |
| **MAIL** | Collection `mail`. Dispatcher tạo doc; Trigger Email ghi `delivery` trên cùng doc. Ref kênh = `mail/{id}` |
| **PUSH** | FCM notification (banner) qua Admin SDK. Mỗi lần thử một doc `notification_tx_logs`. Không ghi log PUSH vào `mail` |
| **Token** | Chỉ collection `fcm_tokens`. API CrewLink + Admin SDK. Không bảng Postgres |
| Response về monolith | Ref từng kênh nằm trong `channels_result`. Success → insert history rồi xóa message (D9), rồi mới gửi data message IN_APP |

### MAIL — 🟢 đã chốt D3: Firebase Extension

Chọn **B**. Loại A (SMTP/SendGrid trong JVM + tự ghi tx log) và C (hoãn MAIL).

| Option | Kết quả |
|---|---|
| A. SMTP/SendGrid + ghi tx log Firebase thủ công | Loại — hai hệ thống, log dễ lệch |
| B. Firebase Extension Trigger Email | **Chốt.** Log/tx là document Firestore do extension cập nhật |
| C. Hoãn MAIL | Loại — MAIL thuộc Phase 1 (mục 1) |

Cách chạy: notification module ghi một document (người nhận, subject, body đã render). Extension đọc document, gửi mail qua SMTP URI cấu hình phía extension (ops), rồi ghi `delivery.state` / lỗi lên cùng document. Ref kênh mail trong `channels_result` trỏ `mail/{id}`. CrewLink không giữ SMTP credential.

### Credential & cấu hình

```text
CREWLINK_FIREBASE_ENABLED=true
CREWLINK_FIREBASE_CREDENTIALS_JSON=...   # hoặc path file, không commit
CREWLINK_MAIL_COLLECTION=mail
CREWLINK_FIREBASE_TX_COLLECTION=notification_tx_logs
CREWLINK_FCM_TOKEN_COLLECTION=fcm_tokens
CREWLINK_WEB_ORIGIN=https://...          # D10, ghép với data.path trong mail
```

---

## 7. 🟢 Luồng kỹ thuật trong monolith (Modulith + Outbox)

```mermaid
flowchart TB
    subgraph producers [Modules nghiệp vụ]
      E[employee]
      C[contract]
      L[leave / attendance / …]
    end

    subgraph platform_api [platform public API]
      NS[NotificationService]
    end

    subgraph noti_mod [notification module]
      IMPL[NotificationServiceImpl]
      RENDER[TemplateRenderer]
      DISP[FirebaseDispatcher]
    end

    subgraph pg [PostgreSQL]
      PREF[(notification_preference)]
      TPL[(notification_template)]
      MSG[(notification_message)]
      HIST[(notification_history)]
      OUT[(event_publication Modulith)]
    end

    subgraph fb [Firebase layer]
      TXLOG[(tx / provider logs)]
      FCM[FCM / mail bridge]
      TOK[(device tokens)]
    end

    E --> NS
    C --> NS
    L --> NS
    NS --> IMPL
    IMPL --> TPL
    IMPL --> PREF
    IMPL --> RENDER
    IMPL --> MSG
    IMPL --> OUT
    OUT --> DISP
    DISP --> FCM
    FCM --> TXLOG
    FCM --> TOK
    DISP -->|success: insert history, DELETE message| HIST
    DISP --> HIST
    DISP -->|MAIL lỗi: FAILED + next_attempt_at, không history| MSG
```

**Async — đã chốt:** insert `notification_message` trong TX Postgres →
publish outbox → `@ApplicationModuleListener` gọi Firebase **sau commit**. Khi MAIL (nếu có trong tập) đã có document `mail`: mở TX ngắn insert history (đó là IN_APP xong) rồi xóa message. Sau commit history mới gửi FCM data. Lỗi ghi `mail`: cập nhật `FAILED` và `next_attempt_at`, **không ném lỗi** để Modulith coi publication đã xong. Lịch 2s / 30s / 60s do `@Scheduled` trong module notification đọc `(status, next_attempt_at)`, không dùng backoff republish của Modulith. Process chết giữa chừng thì `republish-outstanding-events-on-restart` gửi lại; id document `mail` = id message nên ghi lại không tạo doc thứ hai. Hết 3 lần chờ vẫn lỗi → `DEAD`. `scheduled_at` chỉ là giờ hẹn ban đầu.

---

## 8. 🟢 REST API web

> **ĐÃ CHỐT (2026-10-03).** Cùng kiểu `/api/settings/me`. User lấy từ JWT. `tenantId` query bắt buộc. Không API mobile, không API template.

| Method | Path | Auth | Việc |
|---|---|---|---|
| GET | `/api/notifications/me?tenantId=` | JWT | Chuông: history của user, chỉ dòng có IN_APP, mới nhất trước, kèm `read_at` |
| GET | `/api/notifications/me/unread-count?tenantId=` | JWT | Số chuông IN_APP có `read_at` null |
| POST | `/api/notifications/me/{historyId}/read` | JWT | Ghi `read_at`. Id là `history.id` |
| POST | `/api/notifications/me/read-all?tenantId=` | JWT | Đánh dấu mọi chuông IN_APP của user |
| GET | `/api/notifications/me/preferences?tenantId=` | JWT | Ba cờ `inAppEnabled`, `mailEnabled`, `pushEnabled` |
| PUT | `/api/notifications/me/preferences?tenantId=` | JWT | Sửa ba cờ đó |
| POST | `/api/notifications/me/push-tokens` | JWT | Body `token`, `userAgent`. Upsert `fcm_tokens` theo token |
| DELETE | `/api/notifications/me/push-tokens?token=` | JWT | Xóa token khi logout hoặc token mới |

Handler bỏ qua user id trong body. Sai `tenantId` thì danh sách rỗng. Không mã `NOTIFICATION_READ` hay `NOTIFICATION_ADMIN` trong Phase 1. Không `GET /history`. Log Firebase không có API Postgres.

---

## 9. 🟢 Kế hoạch vòng build module

> **ĐÃ CHỐT (2026-10-03).** ECC làm đúng các bước dưới. Producer và template nghiệp vụ để mục 11.
> Cách xếp class và thứ tự vòng: [notification-build-architect.md](notification-build-architect.md), [notification-build-workflow.md](notification-build-workflow.md).

1. **Schema.** Migration Flyway mới, colocate `vn/crewlink/notification/db/migration`. Bốn bảng đúng ERD mục 5, gồm `next_attempt_at`, `attempt_count`, `channels_result`. History có `message_id` không FK, `idempotency_key`, `read_at`. Unique idempotency trên message và history. Không cột `extras`, không `firebase_ref`, message không có status `SUCCESS`.
2. **Copy preference trong cùng migration.** Đọc `user_settings` của hai key `notification.email.enabled` và `notification.push.enabled`. Tenant = `users.employee_id` → `employees.tenant_id`. User không có employee thì bỏ qua. Chỉ copy user đã có ít nhất một key; key còn lại coi là `true`; `in_app_enabled = true`. Rồi `DELETE` hai key ở `user_settings` và `setting_definitions`. Sau đó bỏ hằng khỏi `PlatformSettings` và sửa test setting. Không trông `./crew upgrade` xóa dữ liệu cũ.
3. **Gửi.** `NotificationService` ở `vn.crewlink.platform`, trả `UUID` message. Impl trong `vn.crewlink.notification`: locale từ `user.locale`, thiếu bản thì `vi`; kênh = ứng viên ∩ preference; giao rỗng thì message `SKIPPED`. Validate `data` null hoặc `path` bắt đầu bằng `/`.
4. **Dispatcher.** Sau commit, listener gửi một lần. MAIL xong = document `mail` đã tạo, id doc = id message, không chờ `delivery.state`. PUSH không chặn: không token = `SKIPPED_NO_TOKEN`. Khi MAIL (nếu có) xong: insert history, xóa cứng message, rồi FCM data (`historyId`, `path`). Lỗi data message không xóa history. Lỗi ghi `mail`: `FAILED`, không history, không ném ra khỏi listener. `@Scheduled` lấy `PENDING`/`FAILED` đến `next_attempt_at`, chờ 2s, 30s, 60s, rồi `DEAD`.
5. **REST.** Đúng mục 8. JWT, không permission `NOTIFICATION_*`, không `GET /history`, không API template.
6. **Test.** `CREWLINK_FIREBASE_ENABLED=false` và double cho ghi `mail` / FCM. Template do test insert qua `JdbcTemplate`, không seed nghiệp vụ trong Flyway. Case: giao kênh rỗng → `SKIPPED`; idempotency còn sau khi xóa message; success thì có history và hết message; mail lỗi thì chưa history, `next_attempt_at` đúng ba mốc rồi `DEAD`; thiếu locale dùng `vi`; path không bắt đầu bằng `/` thì từ chối; `SKIPPED_NO_TOKEN` vẫn có history khi tập không phụ thuộc PUSH và MAIL đã xong; MAIL lỗi thì chưa history kể cả PUSH bị bỏ; data message lỗi không xóa history; 401 khi không JWT. `ModularityTests` xanh. `./mvnw clean verify`.
7. **README** `vn/crewlink/notification/README.md`: schema, API, retry, lối gọi `notify`. Không sửa `ContractService`. Không thêm query employee → user.

---

## 10. 🟢 Danh sách quyết định

Checklist đóng. Không còn quyết định mở cho vòng build module. Phạm vi producer nằm ở mục 11.

- [x] **D0.** Public interface (+ command/DTO) đặt ở `vn.crewlink.platform`, inject impl kiểu `SettingService` — **đã chốt**.
- [x] **D4′.** ~~delivery/provider_log trên Postgres~~ → **Không**: log/tx ở Firebase; PG chỉ message + history sau success *(feedback 2026-10-03)*.
- [x] **D1.** Tách module **`vn.crewlink.notification`** (Spring Modulith, depends `platform`) — **đã chốt**. Không impl trong `platform.internal`.
- [x] **D2.** Tên interface: **`NotificationService`** (song song `SettingService`) — mặc định đã chốt cùng D0; reopen nếu cần.
- [x] **D3.** MAIL = **Firebase Extension Trigger Email** (`firestore-send-email`) — **đã chốt**. Monolith ghi doc Firestore; extension gửi và ghi `delivery` (tx log). Không SMTP client trong JVM; không hoãn kênh MAIL.
- [x] **D5.** **Hướng B — đã chốt.** SoT bật/tắt kênh = `notification_preference`. Copy một lần hai key `PlatformSettings` rồi gỡ chúng. Không có dòng = ba kênh bật. Ứng viên (caller hoặc `channel_default`) ∩ cờ đang bật; preference không thêm kênh. Giao rỗng → message `SKIPPED`. Theme/locale ở lại platform.
- [x] **D6.** **Template bắt buộc 100% — đã chốt.** `templateCode` luôn có. Không field `title`/`body` trên command, không override. Thiếu template, inactive, hoặc thiếu param theo `data_schema` thì từ chối trước khi ghi message. Câu tự do đi qua `params` của template có sẵn.
- [x] **D7.** **Producer tự tách — đã chốt.** Một `notify` = một `users.id`. Không expand phòng ban. Nhiều người thì producer gọi nhiều lần; `idempotencyKey` kèm user đó. Map employee → user là việc của producer.
- [x] **D8.** **Lối A — đã chốt.** Phase 1 không có listener domain event trong notification. Producer gọi `notify` trong transaction của mình. `scanExpiry` sẽ gọi thẳng `notify` khi làm mục 11; vòng build module chưa sửa job. Không tạo event chỉ để notification nghe.
- [x] **D9.** **Xóa cứng sau history — đã chốt.** Firebase success → insert `notification_history` rồi `DELETE` message trong cùng TX. Không soft-delete, không giữ dòng `SUCCESS`. `FAILED` / `DEAD` / `SKIPPED` ở lại message. `read_at` và inbox IN_APP nằm trên history. `idempotency_key` copy sang history để lần gọi lại không gửi trùng.
- [x] **D10.** **Deep-link Phase 1 = web — đã chốt.** `data` là `null` hoặc map có `path` tương đối (`/contracts/...`). Không host, không `https://`, không scheme app, không tên màn mobile. Web inbox điều hướng tới `path` trên cùng origin. Mail ghép `CREWLINK_WEB_ORIGIN` + `path`. Producer chọn path; notification chỉ kiểm tra dạng.
- [x] **D11.** **Đã chốt.** MAIL log = `mail`. PUSH banner và tín hiệu IN_APP cùng FCM + `fcm_tokens`, log ở `notification_tx_logs`. IN_APP không có collection inbox: data message chỉ mang `historyId` và `path` để tab đang mở refetch history. Không token hoặc tín hiệu lỗi không xóa history. Token ghi qua API CrewLink + Admin SDK.
- [x] **D12.** **Phase 1 chỉ preference USER — đã chốt.** Không merge group. Không có dòng = ba kênh bật. Sau này phòng ban là sàn trên chuỗi `org_unit` của điều động hiệu lực (user không bật lại kênh đơn vị hoặc cha đã tắt). Chưa áp sàn ở lần gửi Phase 1 vì chưa có API user → đơn vị cha.
- [x] **D13.** **Không tạo group notification — đã chốt cùng D12.** Không dùng role IAM. Subject sau này là `org_unit_id` của `EmployeeAssignment` hiệu lực, không phải entity mới. `head_employee_id` / `manager_id` là người nhận, không phải nhóm preference.
- [x] **D14.** **A cho IN_APP + MAIL, PUSH best-effort — đã chốt.** History chỉ khi IN_APP (nếu có trong tập) và document `mail` (nếu có) đều xong. MAIL lỗi → `FAILED`, chưa chuông, retry. PUSH không token = `SKIPPED_NO_TOKEN`. FCM lỗi chỉ ghi `channels_result`, không chặn history hay mail. Data message IN_APP không tính. Không chờ `delivery.state`.

---

## 11. 🟡 Phụ lục — Trigger nghiệp vụ

Vòng producer submit/approve (2026-10-15) đã gắn: `TASK_ASSIGNED` (+ delegate),
`LEAVE_DECISION`, `EXPLANATION_DECISION`, `DELEGATION_GRANTED`, timesheet/dispute
(`TIMESHEET_*`, `DISPUTE_*`), `SIGNATURE_REQUESTED` / `CONTRACT_SIGNED` (seed `V53`).

Còn ngoài vòng:

- Không sửa `ContractService.scanExpiry`. Lối D8 vẫn là job gọi `notify`, nhưng job chỉ có `employeeId`. Map qua `UserDirectory` khi làm; nhân viên không có tài khoản không được làm fail cả scan.
- Không seed template `CONTRACT_EXPIRY`. Mục 3.1.7 có title và param `name`, `dueOn`, chưa khóa `path`.
- `ASSIGNMENT_CHANGED`, `SECURITY_ALERT`, payroll lock.

| Nguồn | Sự kiện / hành động | type đề xuất | Kênh mặc định |
|---|---|---|---|
| Contract | Expiry alert job | `CONTRACT_EXPIRY` | IN_APP + MAIL |
| Employee | Reassign | `ASSIGNMENT_CHANGED` | IN_APP + PUSH |
| Leave | Approved / Rejected | `LEAVE_DECISION` | IN_APP + PUSH + MAIL ✅ |
| IAM | Password / security | `SECURITY_ALERT` | MAIL + PUSH |
| Workflow | Task assigned | `TASK_ASSIGNED` | IN_APP + PUSH + MAIL ✅ |

---

## 12. 🟢 Lịch sử review

| Ngày | Người | Thay đổi status / ghi chú |
|---|---|---|
| 2026-10-03 | AI draft | Tạo tài liệu lần đầu — toàn bộ mục 🔴 |
| 2026-10-03 | ECC follow-up | Bổ sung precedent `AuditTrail` / `integration` retry / `contract_expiry_alerts`; củng cố khuyến nghị tách module; thêm option tên `NotificationGateway` |
| 2026-10-03 | Review ERD | Postgres slim: preference user/group + template + message + history; bỏ delivery/provider_log; Firebase giữ tx log; success → update message + insert history. Mục 5–7 → 🟡 |
| 2026-10-03 | Chốt D0/D2 | Interface ở `platform` kiểu `SettingService` → `NotificationService`. Mục 2 & 4 → 🟢. D1 (tách module) vẫn mở |
| 2026-10-03 | Chốt D1 | Module riêng `vn.crewlink.notification`; không nhét `platform.internal` |
| 2026-10-03 | Chi tiết 3.1 | Mở rộng happy path: actors, I/O, bước 1–7, multi-channel rule, ví dụ CONTRACT_EXPIRY. Mục 3 → 🟡; thêm D14 |
| 2026-10-03 | Chốt mục 1 | Charter Phase 1 → 🟢. Tách IN_APP (inbox Postgres + REST poll) khỏi Firebase; MAIL vẫn trong phase, nhà vận chuyển để D3. Message ghi lúc nhận lệnh; history chỉ sau success |
| 2026-10-03 | Chốt D3 | MAIL = Firebase Extension Trigger Email. Loại SMTP trong JVM và hoãn MAIL. Mục 6 vẫn 🟡 vì D11 |
| 2026-10-03 | Chốt D5 | Hướng B: preference là SoT kênh; gỡ email/push keys khỏi `PlatformSettings`. Ứng viên ∩ preference; mail-only không kéo push/in-app |
| 2026-10-03 | Chốt D6 | Template 100%. Không ad-hoc title/body. Nội dung biến thiên nằm trong `params` |
| 2026-10-03 | Chốt D7 | Producer tự tách người nhận. `notify` một `users.id`. Không expand group trong notification |
| 2026-10-03 | Chốt D8 | Lối A: producer gọi `notify`. Không listener domain event trong Phase 1. Contract expiry đi từ `scanExpiry` |
| 2026-10-03 | Chốt D9 | Success: insert history rồi xóa cứng message. Inbox/`read_at`/idempotency key chuyển sang history |
| 2026-10-03 | Chốt D10 | Deep-link Phase 1 chỉ path web tương đối. Không schema mobile |
| 2026-10-03 | Chốt D11 | `mail` + `notification_tx_logs` + `fcm_tokens`. IN_APP poll REST, không qua Firebase. Mục 6 → 🟢 |
| 2026-10-03 | Bổ sung D11 | IN_APP thêm FCM data message (`historyId`, `path`) sau history. Chuông vẫn là REST. Tín hiệu lỗi không làm fail kênh |
| 2026-10-03 | Chốt D12/D13 | Phase 1 chỉ preference USER. Không group mới, không role. Sàn phòng ban theo org unit để sau |
| 2026-10-03 | Chốt D14 | IN_APP và MAIL cùng xong mới có history. PUSH không chặn. MAIL xong = đã tạo doc `mail` |
| 2026-10-03 | Chốt return `notify` | Trả `UUID` message id. Không `NotificationResult` |
| 2026-10-03 | Chốt retry MAIL | 3 lần chờ 2s, 30s, 60s rồi `DEAD`. `next_attempt_at` tách khỏi `scheduled_at` |
| 2026-10-03 | Chốt locale template | Đọc `user.locale` của người nhận. Thiếu bản thì `vi`. Command không truyền locale |
| 2026-10-03 | Bỏ extras Phase 1 | Không cột `extras`. Không quiet hours, không locale trên preference |
| 2026-10-03 | Chốt REST | `/api/notifications/me` + JWT. Có đăng ký/xóa push token. Không quyền riêng, không API template |
| 2026-10-03 | Chốt vòng build | Mục 3, 5, 7, 9, 10 → 🟢. Copy preference bằng Flyway, không bằng `crew upgrade`. Retry 2s/30s/60s do scheduler; listener mail lỗi không ném. Producer, API employee → user và seed `CONTRACT_EXPIRY` để mục 11. ECC được chạy full round theo mục 9 |
| 2026-10-03 | Architect và workflow | `docs/notification-build-architect.md`, `docs/notification-build-workflow.md`. Vòng ECC bắt đầu từ lát test của workflow |
| 2026-10-03 | Implement vòng build | Module `vn.crewlink.notification`, SPI `NotificationService`, migration V32, REST `/api/notifications/me`. Mục 11 vẫn ngoài vòng |
| 2026-10-15 | ECC producer mục 11 | Gắn notify submit/approve (workflow/leave/attendance/contract) + seed `V53` (đổi từ V52 sau khi main lấy V52 cho attendance web punch). `CONTRACT_EXPIRY` / scanExpiry vẫn ngoài |

---

*Mục 2, 3, 4, 5, 7, 8, 9 đã 🟢. Mục 11 một phần (submit/approve); còn expiry/scan/assignment/IAM.*
