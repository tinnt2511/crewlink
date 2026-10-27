# Post — Posts & Blogs nội bộ công ty

Module sở hữu nội dung do nhân viên tạo, theo tài liệu *Thiết kế chi tiết Module Posts & Blogs (ADR-001 → ADR-010, ERD)*:

- **Posts**: bài ngắn trên bảng tin, văn bản thuần kèm mention, ảnh/tệp, tag; đăng ngay không duyệt; moderator ẩn, gỡ, ghim.
- **Blogs**: bài dài rich-text (JSON ProseMirror/TipTap), tiêu đề, slug, tóm tắt, ảnh bìa, chuyên mục, tag; có quy trình duyệt trước khi xuất bản, lưu revision và lịch sử duyệt. Hai phạm vi: `COMPANY` (nội bộ) và `PUBLIC` (người ngoài đọc không cần đăng nhập).
- **Dùng chung**: tag, bình luận một cấp và cảm xúc (LIKE/LOVE/HAHA/WOW/SAD/ANGRY) theo tham chiếu đa hình `(target_type, target_id)`.

PostgreSQL là nguồn sự thật; module không có read model đồ thị và chưa phát domain event (xem "Ghi chú so với ADR").

Phụ thuộc (`package-info.java`): `platform`, `iam` (`DataScopeService`, `UserDirectory`, `PermissionPatch`), `storage` (`StorageService.storeForRecord`, `RecordFilePolicy`), `audit` (`AuditTrail`), `employee` (`EmployeeQuery.findAssignmentAt` — đơn vị hiện tại của nhân viên), `organization` (`OrganizationQuery.parentAt`, `orgUnitIds`). Không import `*.internal` của module khác.

## Ghi chú so với ADR/ERD (chỗ triển khai khác tài liệu và lý do)

| Điểm trong ADR/ERD | Triển khai | Lý do |
| :--- | :--- | :--- |
| ADR-002 "Group" từ module Groups, bảng `group_members` | `group_id` tham chiếu `org_units`; thành viên = đơn vị của điều động hiện tại **và mọi đơn vị cha** | Hệ thống chưa có module Groups; phòng ban là "nhóm" tự nhiên trong HR. Bài của phòng hiện cho cả các tổ con. Khi có module Groups chỉ cần đổi `ContentAccess.groupsOf` và FK |
| ADR-003 Blog nhận `body_html` đã sanitize | Server **tự sinh** `body_html` từ `body_json` theo danh sách trắng node/mark (`BlogBodyRenderer`), mọi chữ được escape; node lạ → `400` | Không cần thư viện sanitizer, không thể lọt HTML lạ dù client gửi gì; tác giả biết ngay khi nội dung không được hỗ trợ thay vì bị mất lặng lẽ |
| ADR-003 ảnh nhúng trong nội dung | Node `image` dùng `attrs.mediaId` (ảnh đã tải lên chính blog đó), HTML ra `<img data-media-id>` | Ảnh nằm ở storage riêng tư, signed URL hết hạn sau 10 phút nên không ghi cứng URL vào HTML |
| ADR-005 cờ `is_edited` | Suy ra từ `edited_at IS NOT NULL` (`edited` trong response) | Tránh hai cột có thể lệch nhau |
| ADR-006 Comments/Reactions là module khác, counter cập nhật qua event `CommentCreated`/`ReactionToggled` | Bình luận/cảm xúc nằm trong module này (bảng `content_comments`/`content_reactions` đa hình), counter cập nhật **đồng bộ** bằng `UPDATE ... SET x = x + :delta` trong cùng transaction | Giữ tính năng bình luận/cảm xúc có sẵn; cùng module nên không cần eventual consistency. Cột `target_type` vẫn đa hình để tách module sau này không phải đổi schema |
| ADR-007 bảng `media` riêng, upload presigned URL | Dùng `stored_files` của module storage làm bảng media; upload multipart qua backend | Storage đã có kiểm quyền theo hồ sơ (`RecordFilePolicy`), magic byte, signed URL; presigned PUT thẳng lên S3 sẽ bỏ qua các kiểm tra đó |
| ADR-009 mã `post.update.own`… | `POST_UPDATE_OWN`… (UPPER_SNAKE theo repo); ".any" không có mã riêng mà đi qua `POST_MODERATE`/`BLOG_MANAGE`; thêm `CONTENT_INTERACT` cho bình luận/cảm xúc | ADR để phần bình luận/cảm xúc cho module khác nên không có mã quyền tương ứng |
| ERD bảng nối PK ghép | Bảng nối vẫn có `id` UUIDv7 (`BaseEntity`) + `UNIQUE` cặp khoá | Quy ước repo: mọi entity extend `BaseEntity` |
| — (bổ sung) | `tenant_id` trên mọi bảng gốc; tag/chuyên mục/slug riêng từng công ty | Hệ thống nhiều công ty |
| ADR-002 visibility `COMPANY`/`GROUP`/`PRIVATE` cho cả post và blog | Blog chỉ còn `COMPANY`/`PUBLIC` (`BlogVisibility`, V79 bỏ cột `blogs.group_id`); post giữ nguyên | Yêu cầu nghiệp vụ: blog là kênh truyền thông của công ty — hoặc nội bộ, hoặc công khai ra ngoài |
| — (bổ sung) | Blog: rút bài khỏi hàng chờ (`withdraw`), người duyệt không tự duyệt bài mình, sửa bài đã xuất bản cần `BLOG_PUBLISH` | Tránh duyệt một bản khác bản đã đọc; tránh tự duyệt; giữ kiểm duyệt cho bài đang hiển thị |
| Giả định #5 (chưa có hẹn giờ/bookmark) | Chưa làm | Đúng phạm vi tài liệu |

Điểm cần chốt với người duyệt ADR: (1) "Group" = phòng ban có đúng ý không, hay cần module Groups riêng; (2) có cần mở lại bài `ARCHIVED` không (hiện là trạng thái cuối); (3) tên `target_type`/event nếu sau này tách Comments/Reactions thành module riêng.

## Quy tắc nghiệp vụ

### Thành viên và phạm vi hiển thị

- **Thành viên công ty**: có permission tương ứng và hoặc có phạm vi `COMPANY` trên tenant (scope null = mọi tenant), hoặc là nhân viên của tenant. Người ngoài công ty nhận `403`; nội dung của công ty khác truy cập qua tenant của mình nhận `404`.
- **Visibility của post** (`COMPANY` mặc định, `GROUP`, `PRIVATE`): `GROUP` bắt buộc `groupId` là đơn vị của công ty, loại khác không được kèm `groupId` (CHECK ở DB). Người đăng bài `GROUP` phải thuộc đơn vị đó (hoặc là người kiểm duyệt).
- **Ai thấy gì**: tác giả và người kiểm duyệt (`POST_MODERATE` cho post, `BLOG_MANAGE` cho blog, phạm vi `COMPANY`) thấy mọi bài khi mở trực tiếp; người khác thấy `COMPANY`, `GROUP` của đơn vị mình/đơn vị cha. Không được xem thì `404` (không lộ sự tồn tại). Bảng tin không trộn bài `PRIVATE` của người khác kể cả với người kiểm duyệt; bài `GROUP` hiện trên bảng tin của người kiểm duyệt.
- **Visibility của blog** (`COMPANY` mặc định, `PUBLIC`; gửi `GROUP`/`PRIVATE` → `400`): bài đã xuất bản/lưu trữ thì mọi thành viên công ty đều thấy cả hai loại. `PUBLIC` thêm người ngoài đọc qua `/api/public/blogs/...` không cần JWT — chỉ bài `PUBLISHED` (danh sách) hoặc `PUBLISHED`/`ARCHIVED` (mở bằng id/slug); bài `COMPANY`, bản nháp, chờ duyệt → `404` như không tồn tại. Đổi visibility là sửa bài (bài đã xuất bản cần `BLOG_PUBLISH`); chuyển `PUBLIC → COMPANY` thì người ngoài mất quyền đọc ngay.

### Posts

- Nội dung 1–5000 ký tự, văn bản thuần, cắt khoảng trắng hai đầu. Mention viết `@[userId]`, tối đa 20 người/bài, chỉ nhắc người đang hoạt động của cùng công ty (`400` nếu không); `mentions` trong response trả tên để client thay vào.
- Tag: tối đa 10/bài, mỗi tag ≤ 50 ký tự, tạo ngầm nếu chưa có; so khớp theo slug không dấu ("Ra mắt" ≡ "ra mat").
- Chỉ tác giả sửa (`editedAt` ghi lần sửa cuối, `edited = true`); sửa thì đồng bộ lại tag và mention theo nội dung mới.
- **Ẩn** (ADR-004, chỉ `POST_MODERATE`): bắt buộc lý do; bài ẩn bỏ ghim, biến mất khỏi bảng tin, chỉ tác giả/người kiểm duyệt mở được và không nhận bình luận/cảm xúc mới (`409`). Ẩn/bỏ ẩn lặp lại không lỗi.
- **Gỡ**: tác giả (`POST_DELETE_OWN`) hoặc `POST_MODERATE`. Xoá mềm (`deleted_at`, `deleted_by`), tự bỏ ghim.
- **Ghim**: chỉ `POST_MODERATE`, tối đa 5 bài/tenant (`409`), bài đang ẩn không ghim được. Ghim lặp lại không đổi `pinnedAt`.
- **Tệp** (ADR-007): ảnh jpg/png/gif/webp hoặc pdf/doc(x)/xls(x)/ppt(x)/txt/csv/zip, ≤ 10 MB, tối đa 10 tệp/bài (khoá dòng bài khi thêm). Content type do server gán theo đuôi, ảnh kiểm magic byte. Lưu `PRIVATE_SIGNED`, `owner_module = 'POST'`. Gỡ tệp chỉ xoá dòng `post_media`; view không lộ `fileId` nên tệp đã gỡ không còn đường xin link.

### Blogs (ADR-004)

```
DRAFT ──submit──▶ PENDING_REVIEW ──approve──▶ PUBLISHED ──archive──▶ ARCHIVED
  ▲  ◀──withdraw──┘      │ reject                ▲
  │                      ▼                       │
  └──── sửa ──── REJECTED                        │
DRAFT/REJECTED/PENDING_REVIEW ──publish (BLOG_PUBLISH, bài của mình)──┘
```

- Tạo → `DRAFT`. Tác giả sửa được khi `DRAFT`/`REJECTED` (sửa bài bị từ chối thì về `DRAFT`). `PENDING_REVIEW` khoá sửa (`409`) — rút lại trước. `PUBLISHED` chỉ sửa thẳng khi tác giả có `BLOG_PUBLISH` (giữ `PUBLISHED`, lưu revision), không thì `403`. `ARCHIVED` không sửa.
- `submit`: từ `DRAFT`/`REJECTED`, lưu revision mới. `approve`/`reject` (`BLOG_REVIEW`, phạm vi `COMPANY`): chỉ bài `PENDING_REVIEW` (`409`), không tự duyệt bài mình (`403`), từ chối bắt buộc lý do. Review ghi `revision_id` của bản đã đọc.
- `publish` (`BLOG_PUBLISH`): bỏ qua duyệt, chỉ cho bài của chính mình. `published_at` giữ lần xuất bản đầu.
- `archive`: tác giả hoặc `BLOG_MANAGE`, chỉ từ `PUBLISHED`. Bài lưu trữ rời danh sách nhưng vẫn mở được, không nhận tương tác mới.
- `delete`: tác giả (`BLOG_DELETE_OWN`) hoặc `BLOG_MANAGE`, xoá mềm.
- Ai đọc được: bài `PUBLISHED`/`ARCHIVED` mọi thành viên công ty (thêm người ngoài nếu `PUBLIC`); `DRAFT`/`REJECTED` chỉ tác giả và `BLOG_MANAGE`; `PENDING_REVIEW` thêm người có `BLOG_REVIEW`. Lịch sử revision/review chỉ tác giả, người duyệt, người quản lý.
- **Slug** (ADR-010): sinh từ tiêu đề (bỏ dấu, `đ → d`), trùng thì thêm `-2`, `-3`…, duy nhất trong công ty (kể cả bài đã xoá). Chỉ đổi theo tiêu đề khi bài **chưa từng xuất bản** để link đã chia sẻ không chết.
- **Nội dung** (ADR-003): `body` là JSON `{"type":"doc", ...}` ≤ 512 KB, sâu ≤ 32 cấp. Node hỗ trợ: `paragraph`, `heading` (level 1–6), `blockquote`, `bulletList`, `orderedList` (`start`), `listItem`, `codeBlock` (`language` a-z0-9+#-), `hardBreak`, `horizontalRule`, `image` (`mediaId`, `alt`), `text`. Mark: `bold`, `italic`, `underline`, `strike`, `code`, `link` (chỉ `http`/`https`/`mailto`, thêm `rel="noopener noreferrer nofollow" target="_blank"`). `readingTimeMin` = ⌈số từ / 200⌉, tối thiểu 1.
- **Ảnh blog**: chỉ ảnh, ≤ 10 MB, tối đa 30/blog, `owner_module = 'BLOG'`. `BlogFilePolicy` cho ký signed URL không cần đăng nhập khi blog đọc công khai được; ảnh vẫn lưu `PRIVATE_SIGNED`. `coverMediaId` và mọi `image.mediaId` phải là ảnh đã tải lên chính blog đó (`400`). Tải ảnh trước rồi cập nhật nội dung.
- **Lượt xem**: tăng nguyên tử khi người khác tác giả mở bài `PUBLISHED` (người đọc công khai không có danh tính nên mọi lượt mở đều tính); số trả về là trước lượt xem đó.
- **Chuyên mục** (`BLOG_MANAGE`): tìm theo `q` so khớp không dấu trên slug của tên (lọc trong bộ nhớ, mỗi công ty chỉ vài chục chuyên mục); tên duy nhất theo slug trong công ty (`409`); tắt (`active = false`) thay vì xoá — blog cũ giữ chuyên mục, blog mới không chọn được (`400`).

### Bình luận & cảm xúc (dùng chung post/blog)

- Muốn tương tác phải xem được đích và có `CONTENT_INTERACT`; post phải đang `PUBLISHED` (không ẩn), blog phải `PUBLISHED` (`409` nếu không).
- Bình luận một cấp, 1–2000 ký tự, đọc cũ → mới (cursor `after`). Người viết sửa (`editedAt`) và xoá; người kiểm duyệt của loại nội dung đó (`POST_MODERATE`/`BLOG_MANAGE`) gỡ bình luận người khác. Xoá mềm, audit `CONTENT_COMMENT DELETED`.
- Cảm xúc: một người một cảm xúc/nội dung (`UNIQUE`); `PUT` loại khác thì đổi loại (không đổi tổng), gửi lại cùng loại không lỗi; `DELETE` lặp lại không lỗi. Response là `ReactionSummary {total, byType, myReaction}`.
- Counter `comment_count`/`reaction_count` trên `posts`/`blogs` cập nhật bằng `UPDATE` nguyên tử trong cùng transaction; entity map cột counter `insertable/updatable = false` để không bao giờ ghi đè giá trị cũ.

### Khác

- Thời gian `pinnedAt`, `hiddenAt`, `editedAt`, `deletedAt`… cắt về micro giây trước khi lưu để response trùng giá trị đọc lại từ Postgres.
- Các API Java có `@Transactional` của module khác (`EmployeeQuery`, `OrganizationQuery`) chỉ gọi dạng không ném lỗi (`findAssignmentAt`, `orgUnitIds`) — exception đi qua proxy giao dịch sẽ đánh dấu rollback-only cả transaction của module này dù đã bắt lỗi.

## Public API & Domain Events

- `PostPermissions` (`PermissionPatch`, module `post`):

  | Mã | ADR-009 | Ý nghĩa | Role mặc định |
  | :--- | :--- | :--- | :--- |
  | `POST_READ` | `post.read` | Xem bảng tin, bình luận, cảm xúc, link tệp | ADMIN, HR, MANAGER, EMPLOYEE |
  | `POST_CREATE` | `post.create` | Đăng bài | ADMIN, HR, MANAGER, EMPLOYEE |
  | `POST_UPDATE_OWN` | `post.update.own` | Sửa bài, gắn/gỡ tệp của mình | ADMIN, HR, MANAGER, EMPLOYEE |
  | `POST_DELETE_OWN` | `post.delete.own` | Gỡ bài của mình | ADMIN, HR, MANAGER, EMPLOYEE |
  | `POST_MODERATE` | `post.moderate` | Ẩn, gỡ, ghim bài; gỡ bình luận người khác | ADMIN, HR |
  | `BLOG_READ` | `blog.read` | Xem blog, chuyên mục, bình luận | ADMIN, HR, MANAGER, EMPLOYEE |
  | `BLOG_CREATE` | `blog.create` | Viết bản nháp, xem "blog của tôi" | ADMIN, HR, MANAGER, EMPLOYEE |
  | `BLOG_UPDATE_OWN` | `blog.update.own` | Sửa, gửi/rút duyệt, lưu trữ, tải ảnh blog của mình | ADMIN, HR, MANAGER, EMPLOYEE |
  | `BLOG_DELETE_OWN` | `blog.delete.own` | Xoá blog của mình | ADMIN, HR, MANAGER, EMPLOYEE |
  | `BLOG_REVIEW` | `blog.review` | Hàng chờ, duyệt/từ chối | ADMIN, HR |
  | `BLOG_PUBLISH` | `blog.publish` | Tự xuất bản/sửa bài đã xuất bản của mình | ADMIN, HR |
  | `BLOG_MANAGE` | `blog.manage` | Xoá/lưu trữ mọi blog, chuyên mục, gỡ bình luận blog, xem bản nháp | ADMIN |
  | `CONTENT_INTERACT` | — | Bình luận, cảm xúc | ADMIN, HR, MANAGER, EMPLOYEE |

  Quyền kiểm duyệt/quản lý (`POST_MODERATE`, `BLOG_REVIEW`, `BLOG_MANAGE`) chỉ có hiệu lực khi gán ở phạm vi `COMPANY`. Sau khi thêm/sửa permission chạy `crew upgrade` để đồng bộ catalog.
- **Domain event**: chưa phát. Khi cần (vd. thông báo khi được mention/bình luận/duyệt bài), thêm record ở package gốc `vn.crewlink.post` theo ADR-006 của repo (`docs/domain-events-guide.md`).
- **Audit** (`AuditTrail`, cùng transaction, chỉ ghi tên trường, không ghi nội dung):
  - `POST`: `CREATED`, `UPDATED`, `DELETED`, `PINNED`, `UNPINNED`, `HIDDEN`, `UNHIDDEN`
  - `BLOG`: `CREATED`, `UPDATED`, `SUBMITTED`, `WITHDRAWN`, `APPROVED`, `REJECTED`, `PUBLISHED`, `ARCHIVED`, `DELETED`
  - `BLOG_CATEGORY`: `CREATED`, `UPDATED`; `CONTENT_COMMENT`: `DELETED`

## Database

Migration `V78__create_post_schema.sql` (tất cả entity extend `BaseEntity`, id UUIDv7) và `V79__blog_visibility_company_public.sql` (blog bỏ `group_id`, visibility chỉ `COMPANY`/`PUBLIC`, bài `GROUP`/`PRIVATE` cũ chuyển về `COMPANY` — không bao giờ tự thành `PUBLIC`; thêm index `ix_blogs_public`):

| Bảng | Nội dung chính | Ràng buộc / index |
| :--- | :--- | :--- |
| `posts` | `tenant_id`, `author_user_id`, `group_id` → `org_units`, `content` (text), `visibility`, `status` (`PUBLISHED`/`HIDDEN`), `edited_at`, `pinned_at/by`, `hidden_at/by/reason`, `comment_count`, `reaction_count`, `deleted_at/by` | độ dài 1–5000; `visibility = 'GROUP' ⇔ group_id IS NOT NULL`; ẩn/ghim/xoá đủ cặp; bài ghim phải đang hiển thị; counter ≥ 0. Index feed `(tenant_id, visibility, group_id, created_at DESC, id DESC)` cho bài hiển thị, `(author_user_id, created_at DESC, id DESC)`, bài ghim |
| `post_media` | `post_id`, `file_id` → `stored_files`, `kind` (`IMAGE`/`FILE`), `sort_order`, `file_name`, `content_type`, `size_bytes` | `UNIQUE (post_id, sort_order)`, `UNIQUE (post_id, file_id)` |
| `post_mentions` | `post_id`, `mentioned_user_id` | `UNIQUE (post_id, mentioned_user_id)`, index theo người được nhắc |
| `tags` | `tenant_id`, `name`, `slug` | `UNIQUE (tenant_id, slug)` |
| `post_tags` / `blog_tags` | `post_id`/`blog_id`, `tag_id` | `UNIQUE` cặp, index theo `tag_id` |
| `blog_categories` | `tenant_id`, `name`, `slug`, `sort_order`, `active` | `UNIQUE (tenant_id, slug)` |
| `blogs` | `tenant_id`, `author_user_id`, `category_id`, `title`, `slug`, `summary`, `body_json` (jsonb), `body_html`, `cover_media_id` → `blog_media`, `visibility`, `status`, `reading_time_min`, `view_count`, `comment_count`, `reaction_count`, `submitted_at`, `published_at`, `archived_at`, `deleted_at/by` | `UNIQUE (tenant_id, slug)`; `status = 'PUBLISHED' ⇒ published_at IS NOT NULL`; `ARCHIVED ⇔ archived_at`; `visibility IN ('COMPANY', 'PUBLIC')`. Index `(tenant_id, published_at DESC, id DESC)` (thêm bản lọc `visibility = 'PUBLIC'` cho trang công khai), `(category_id, published_at DESC)`, tác giả, hàng chờ `(tenant_id, submitted_at)`, GIN full-text `to_tsvector('simple', title \|\| ' ' \|\| coalesce(summary, ''))` |
| `blog_media` | `blog_id`, `file_id` → `stored_files`, `file_name`, `content_type`, `size_bytes` | `UNIQUE (blog_id, file_id)` |
| `blog_revisions` | `blog_id`, `version_no`, `title`, `summary`, `body_json`, `created_by` | `UNIQUE (blog_id, version_no)`; bất biến |
| `blog_reviews` | `blog_id`, `revision_id`, `reviewer_id`, `decision` (`APPROVED`/`REJECTED`), `comment` | từ chối phải có `comment` |
| `content_comments` | `tenant_id`, `target_type` (`POST`/`BLOG`), `target_id` (không FK), `author_user_id`, `content` (≤ 2000), `edited_at`, `deleted_at/by` | index `(target_type, target_id, created_at, id)` cho bình luận còn hiển thị |
| `content_reactions` | `tenant_id`, `target_type`, `target_id`, `user_id`, `reaction_type` | `UNIQUE (target_type, target_id, user_id)`; index đích và người dùng |

Phân trang (ADR-008) luôn theo cursor cặp `(thời điểm, id)` để không bỏ sót bản ghi cùng thời điểm; truy vấn danh sách nhiều bộ lọc nằm ở `ContentQueries` (SQL ghép theo bộ lọc có mặt). Full-text dùng cấu hình `simple` (Postgres không có từ điển tiếng Việt) — tìm có dấu khớp có dấu.

## REST API

Mọi endpoint cần JWT trừ blog công khai (`/api/public/blogs/**`, khai báo trong `PUBLIC_PATHS` của `SecurityConfig`); `@PreAuthorize` kiểm permission, còn quyền theo dữ liệu (thành viên công ty, visibility, tác giả, người kiểm duyệt) kiểm trong service qua `ContentAccess`.

### Posts — base `/api/posts/tenants/{tenantId}`

| Method | Path | Quyền | Body / tham số → kết quả |
| :--- | :--- | :--- | :--- |
| GET | `/posts` | `POST_READ` | `before` (postId), `limit` (1..50, mặc định 20), `groupId`, `authorId`, `tag` (tên hoặc slug) → `PostPage {items, nextBefore}`, mới nhất trước |
| GET | `/posts/pinned` | `POST_READ` | → `PostView[]`, mới ghim trước |
| GET | `/posts/{postId}` | `POST_READ` | → `PostView` |
| POST | `/posts` | `POST_CREATE` | `PostRequest {content, visibility?, groupId?, tags?}` → `201 PostView` |
| PUT | `/posts/{postId}` | `POST_UPDATE_OWN` (tác giả) | `PostRequest` → `PostView` |
| DELETE | `/posts/{postId}` | `POST_DELETE_OWN` (tác giả) / `POST_MODERATE` | → `204` |
| POST | `/posts/{postId}/media` | `POST_UPDATE_OWN` (tác giả) | multipart `file` → `201 PostMediaView` |
| DELETE | `/posts/{postId}/media/{mediaId}` | `POST_UPDATE_OWN` (tác giả) | → `204` |
| GET | `/posts/{postId}/media/{mediaId}/url` | `POST_READ` | → `FileLink {url, expiresAt, fileName, contentType, sizeBytes}`, signed URL 10 phút |
| PUT / DELETE | `/posts/{postId}/pin` | `POST_MODERATE` | → `PostView` |
| PUT | `/posts/{postId}/hide` | `POST_MODERATE` | `HideRequest {reason}` → `PostView` |
| DELETE | `/posts/{postId}/hide` | `POST_MODERATE` | → `PostView` (bỏ ẩn) |
| GET | `/posts/{postId}/comments` | `POST_READ` | `after`, `limit` (1..100) → `CommentPage {items, nextAfter}`, cũ nhất trước |
| POST | `/posts/{postId}/comments` | `CONTENT_INTERACT` | `CommentRequest {content}` → `201 CommentView` |
| PUT | `/posts/{postId}/comments/{commentId}` | `CONTENT_INTERACT` (người viết) | `CommentRequest` → `CommentView` |
| DELETE | `/posts/{postId}/comments/{commentId}` | `CONTENT_INTERACT` (người viết) / `POST_MODERATE` | → `204` |
| GET | `/posts/{postId}/reactions` | `POST_READ` | `type?`, `before`, `limit` (1..100) → `ReactorPage {items [{id, user, type, reactedAt}], nextBefore}` |
| PUT | `/posts/{postId}/reactions` | `CONTENT_INTERACT` | `ReactionRequest {type}` → `ReactionSummary` |
| DELETE | `/posts/{postId}/reactions` | `CONTENT_INTERACT` | → `ReactionSummary` |
| GET | `/tags` | `POST_READ` hoặc `BLOG_READ` | `q` (tiền tố, không dấu), `limit` (1..20) → `TagView[]` |

### Blogs — base `/api/blogs/tenants/{tenantId}`

| Method | Path | Quyền | Body / tham số → kết quả |
| :--- | :--- | :--- | :--- |
| GET | `/blogs` | `BLOG_READ` | `before`, `limit` (1..50), `categoryId`, `tag`, `q` (full-text tiêu đề + tóm tắt) → `BlogPage {items [BlogSummaryView], nextBefore}`, mới xuất bản trước |
| GET | `/blogs/mine` | `BLOG_CREATE` | `status?`, `before`, `limit` → `BlogPage`, mọi trạng thái của chính mình |
| GET | `/blogs/review-queue` | `BLOG_REVIEW` | `after`, `limit` (1..100) → `ReviewQueuePage {items, nextAfter}`, gửi trước lên trước |
| GET | `/blogs/{blogId}` | `BLOG_READ` | → `BlogView` (tăng lượt xem) |
| GET | `/blogs/by-slug/{slug}` | `BLOG_READ` | → `BlogView` |
| POST | `/blogs` | `BLOG_CREATE` | `BlogRequest {title, summary?, body, categoryId?, coverMediaId?, visibility? (COMPANY \| PUBLIC), tags?}` → `201 BlogView` (`DRAFT`) |
| PUT | `/blogs/{blogId}` | `BLOG_UPDATE_OWN` (tác giả) | `BlogRequest` → `BlogView` |
| DELETE | `/blogs/{blogId}` | `BLOG_DELETE_OWN` (tác giả) / `BLOG_MANAGE` | → `204` |
| POST | `/blogs/{blogId}/submit` · `/withdraw` | `BLOG_UPDATE_OWN` (tác giả) | → `BlogView` |
| POST | `/blogs/{blogId}/publish` | `BLOG_PUBLISH` (tác giả) | → `BlogView` |
| POST | `/blogs/{blogId}/approve` | `BLOG_REVIEW` | `ApproveRequest {comment?}` (tuỳ chọn) → `BlogView` |
| POST | `/blogs/{blogId}/reject` | `BLOG_REVIEW` | `RejectRequest {reason}` → `BlogView` |
| POST | `/blogs/{blogId}/archive` | `BLOG_UPDATE_OWN` (tác giả) / `BLOG_MANAGE` | → `BlogView` |
| GET | `/blogs/{blogId}/revisions` · `/reviews` | `BLOG_READ` (tác giả/người duyệt/quản lý) | → `RevisionView[]` / `ReviewView[]`, mới nhất trước |
| POST | `/blogs/{blogId}/media` | `BLOG_UPDATE_OWN` (tác giả) | multipart `file` (ảnh) → `201 BlogMediaView` |
| GET | `/blogs/{blogId}/media/{mediaId}/url` | `BLOG_READ` | → `FileLink` |
| GET/POST/PUT/DELETE | `/blogs/{blogId}/comments[/{commentId}]` | như post, gỡ của người khác cần `BLOG_MANAGE` | như post |
| GET/PUT/DELETE | `/blogs/{blogId}/reactions` | như post | như post |
| GET | `/categories` | `BLOG_READ` | `q?` (không dấu, khớp chuỗi con trong tên: "kien"/"kiện" khớp "Sự kiện"; rỗng hoặc không có chữ/số → cả danh sách) → `CategoryView[]` theo `sortOrder` rồi tên (gồm cả chuyên mục đã tắt) |
| POST | `/categories` | `BLOG_MANAGE` | `CategoryRequest {name, sortOrder?, active?}` → `201 CategoryView` |
| PUT | `/categories/{categoryId}` | `BLOG_MANAGE` | `CategoryRequest` → `CategoryView` |

### Blog công khai — base `/api/public/blogs/tenants/{tenantId}` (không cần JWT, `PublicBlogController`)

| Method | Path | Quyền | Body / tham số → kết quả |
| :--- | :--- | :--- | :--- |
| GET | `/blogs` | — | như `/blogs` nội bộ nhưng chỉ bài `PUBLIC` đã xuất bản; `before` phải là bài công khai (`400` nếu không, để không dò được bài nội bộ) → `BlogPage` |
| GET | `/blogs/{blogId}` · `/blogs/by-slug/{slug}` | — | → `BlogView` (`lastReview = null`, `reactions.myReaction = null`, tăng lượt xem); không công khai → `404` |
| GET | `/blogs/{blogId}/media/{mediaId}/url` | — | → `FileLink` signed URL 10 phút |

Chỉ có thao tác đọc: bình luận/cảm xúc vẫn qua API nội bộ và cần đăng nhập.

### DTO chính

- `PostView {id, tenantId, author {id, fullName, avatarUrl}, content, visibility, groupId, status, tags [TagView], mentions [AuthorView], media [PostMediaView], commentCount, reactions ReactionSummary, pinned, pinnedAt, edited, editedAt, hiddenReason, createdAt}`. `author` cố ý không có phone/email.
- `PostMediaView {id, kind, fileName, contentType, sizeBytes, sortOrder}` — không có `fileId`.
- `BlogSummaryView {id, tenantId, author, title, slug, summary, coverMediaId, category, tags, visibility (COMPANY | PUBLIC), status, readingTimeMin, viewCount, commentCount, reactions, submittedAt, publishedAt, createdAt}`.
- `BlogView` = các trường trên + `body` (JSON gốc), `bodyHtml`, `media [BlogMediaView]`, `lastReview` (chỉ tác giả/người duyệt/quản lý), `archivedAt`, `updatedAt`.
- `ReactionSummary {total, byType {LIKE: n, ...}, myReaction}`; `CommentView {id, targetType, targetId, author, content, editedAt, createdAt}`.

Lỗi trả `ProblemDetail`: `400` input sai (nội dung rỗng/quá dài, visibility/groupId sai, tag không có chữ/số, mention ngoài công ty, body không hợp lệ, ảnh không thuộc blog, chuyên mục không thuộc công ty/đã tắt, cursor không thuộc danh sách, tệp sai loại); `401` thiếu token; `403` thiếu permission, ngoài công ty, không phải tác giả/người kiểm duyệt, tự duyệt bài mình, sửa bài đã xuất bản thiếu `BLOG_PUBLISH`; `404` không tồn tại, đã gỡ, hoặc không được xem; `409` sai trạng thái (sửa khi chờ duyệt, tương tác bài ẩn/chưa xuất bản, ghim bài ẩn…), vượt giới hạn tệp/bài ghim, chuyên mục trùng; `413` tệp vượt giới hạn multipart.

## Kiểm thử

- `ContentTextRulesTest` (unit, không cần Docker): slug tiếng Việt, mention, renderer (escape, danh sách trắng, link không an toàn, lồng quá sâu, thời gian đọc).
- `PostIntegrationTest` (Testcontainers, JWT thật, seed bằng `JdbcTemplate` qua `ContentTestSupport`): đăng bài kèm tag/mention, sửa chỉ tác giả, cảm xúc idempotent và đổi loại, counter trong DB, bình luận phân trang/sửa/xoá, lọc theo tag/tác giả, gợi ý tag; phân trang `before`, tách công ty, ghim/giới hạn ghim, ẩn/bỏ ẩn kèm lý do, gỡ bài, audit; visibility GROUP theo cây đơn vị và PRIVATE; tệp `PRIVATE_SIGNED`, signed URL, giới hạn 10 tệp; `400`/`401`/`403`/`404`.
- `BlogIntegrationTest`: nháp → gửi duyệt → từ chối (lý do) → sửa về nháp + đổi slug → gửi lại → duyệt đúng revision → đọc, lượt xem, tìm full-text/chuyên mục/tag, lịch sử, bình luận/cảm xúc, lưu trữ, audit; tự xuất bản, sửa bài đã xuất bản giữ slug, không tự duyệt, rút lại, quản lý gỡ bình luận/xoá bài, chuyên mục (kể cả lọc `q` không dấu); HTML escape và từ chối node/link lạ, ảnh phải thuộc blog, signed URL sau khi xuất bản; blog `COMPANY` vs `PUBLIC` (thành viên thấy cả hai, người ngoài không token chỉ đọc bài `PUBLIC` đã xuất bản, bài nội bộ/nháp → `404`, cursor nội bộ → `400`, ảnh bài công khai ký link không cần đăng nhập, chuyển về `COMPANY` thì mất quyền đọc công khai); `GROUP`/`PRIVATE` cho blog → `400`; `400`/`401`/`403`/`404`/`409`.

```bash
./mvnw test -Dtest='PostIntegrationTest,BlogIntegrationTest,ContentTextRulesTest'   # riêng module
./mvnw clean verify                                                               # toàn bộ, gồm ModularityTests
```

Hai migration của module được đánh số `V78`/`V79` (trước là `V65`/`V66`, đổi số khi merge `main` vì `main` đã dùng V65–V77). DB local đã chạy bản V65/V66 cũ của nhánh `feat/post` cần reset (`crew reset`) — Flyway sẽ báo checksum/version lạ nếu giữ DB cũ.
