# Deploy backend lên Vercel (demo cá nhân)

Vercel chạy backend Spring Boot qua `Dockerfile.vercel` như một HTTP container
Function. Container có thể scale về 0 và ổ đĩa là tạm thời, vì vậy chỉ dùng
cho demo/test cá nhân; không dùng instance này làm worker hay lưu tệp lâu dài.

## Dịch vụ cần cấu hình

- PostgreSQL managed: tạo database riêng; chạy Flyway khi backend khởi động.
- Redis managed: dùng host, port, username/password và bật TLS theo thông tin
  nhà cung cấp.
- Tệp đính kèm đang dùng local storage theo mặc định, nên tệp sẽ mất khi
  instance bị thay thế. Muốn lưu bền cần cấu hình S3-compatible storage.

Chỉ chọn các gói có giới hạn chi phí cứng ở mức 0 USD. Một số nhà cung cấp
chuyển sang tính phí theo mức dùng khi thêm thẻ thanh toán; không thêm payment
method hoặc nâng gói cho cấu hình demo này.

## Environment Variables

Đặt trong Vercel Project Settings → Environment Variables, tối thiểu cho
Production và Preview:

| Variable | Giá trị |
| --- | --- |
| `JWT_SECRET` | Chuỗi ngẫu nhiên tối thiểu 32 byte |
| `DB_HOST` | Host PostgreSQL |
| `DB_PORT` | Port PostgreSQL (thường `5432`) |
| `DB_NAME` | Tên database |
| `DB_USERNAME` | User database |
| `DB_PASSWORD` | Password database (secret) |
| `DB_SSL_MODE` | `require` với PostgreSQL managed |
| `REDIS_HOST` | Host Redis |
| `REDIS_PORT` | Port Redis |
| `REDIS_USERNAME` | Username nếu nhà cung cấp cấp |
| `REDIS_PASSWORD` | Password Redis (secret) |
| `REDIS_SSL_ENABLED` | `true` nếu nhà cung cấp yêu cầu TLS |
| `CREWLINK_CHAT_WS_ALLOWED_ORIGINS` | Origin frontend, ví dụ `https://crewlink-reactjs.vercel.app` |
| `CREWLINK_WEB_ORIGIN` | Origin frontend |
| `SSO_SUCCESS_REDIRECT_URI` | Callback FE, mặc định `https://crewlink-reactjs.vercel.app/login/sso` trong profile Vercel |
| `STORAGE_TYPE` | `local` cho demo; tệp sẽ không bền vững |

Không dùng thông tin database local trong `.env`. Không seed user thật qua
migration; tài khoản demo chỉ tạo trong database demo riêng.

## Triển khai

1. Import `tinnt2511/crewlink` trong Vercel workspace cá nhân.
2. Chọn nhánh `main`, root directory `/`. `vercel.json` chọn preset
   `container`; Vercel dùng `Dockerfile.vercel` để build ứng dụng.
3. Khai báo các biến môi trường trên, sau đó deploy lại. Entrypoint chạy
   `crew upgrade` trước khi mở HTTP server; lệnh này áp dụng Flyway migration
   rồi đồng bộ permissions/settings.
4. Kiểm tra `GET /actuator/health` và các API cần thiết.

Docker entrypoint bật profile `vercel`. Profile này khóa WebSocket chat về
origin FE và đặt callback SSO về FE Vercel; có thể override bằng các biến môi
trường ở bảng trên. FE Vercel rewrite `/api/*` về backend production, còn luồng
OAuth bắt đầu trực tiếp trên domain backend để Spring tạo callback đúng host.

`Dockerfile.vercel` chạy `crew upgrade` trước ứng dụng. Vercel có thể tạo lại
instance sau khi scale về 0, nên lệnh upgrade chạy lại ở mỗi lần khởi động
instance; tác vụ này idempotent và được khóa ở DB. Sau đó web context tắt
Flyway để tránh áp migration lần thứ hai. Các biến `DB_HOST`, `DB_PORT`,
`DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` phải có sẵn cho CLI upgrade.

`crew migrate` hiện chỉ compile source và nhắc khởi động ứng dụng để nạp
migration; không cần gọi thêm khi deploy Vercel vì `crew upgrade` đã chạy
Flyway migration cùng bước đồng bộ catalog. Lệnh `crew seed` chỉ dành cho dữ
liệu development, không chạy tự động khi deploy.

Entrypoint vẫn bật lazy bean initialization và giảm mức tối ưu JIT để Spring
Boot mở cổng sớm hơn trong giới hạn thời gian khởi động container của Vercel.

Vercel container là stateless Function, nên job `@Scheduled` có thể chạy lại
khi instance khác được tạo. Không dựa vào lịch chạy trên bản demo này cho xử lý
nghiệp vụ quan trọng. Giới hạn Hobby của Vercel áp dụng; khi hết quota miễn phí,
request/build có thể bị giới hạn cho tới kỳ quota tiếp theo.
