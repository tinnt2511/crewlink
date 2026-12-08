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
3. Khai báo các biến môi trường trên, sau đó deploy lại. Container mở HTTP
   sau khi ứng dụng và Flyway khởi động; khi health endpoint phản hồi, nó chạy
   `crew upgrade` ở nền để đồng bộ permissions/settings.
4. Kiểm tra `GET /actuator/health` và các API cần thiết.

Docker entrypoint bật profile `vercel`. Profile này khóa WebSocket chat về
origin FE và đặt callback SSO về FE Vercel; có thể override bằng các biến môi
trường ở bảng trên. FE Vercel rewrite `/api/*` về backend production, còn luồng
OAuth bắt đầu trực tiếp trên domain backend để Spring tạo callback đúng host.

`scripts/vercel-entrypoint.sh` khởi động web app trước để Vercel thấy cổng HTTP
trong giới hạn startup. Flyway chạy trong lần khởi động ứng dụng như các môi
trường khác. Khi `/actuator/health` phản hồi, entrypoint chạy `crew upgrade` ở
nền; thao tác này idempotent, được khóa ở DB và log lỗi nếu không hoàn tất.
Vercel có thể tạo lại instance sau khi scale về 0 nên upgrade có thể chạy lại.
Các biến `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` phải có
sẵn cho cả ứng dụng và CLI upgrade.

`crew migrate` hiện chỉ compile source và nhắc khởi động ứng dụng để nạp
migration; không cần gọi thêm khi deploy Vercel vì Flyway chạy lúc app startup.
Lệnh `crew seed` chỉ dành cho dữ
liệu development, không chạy tự động khi deploy.

Entrypoint bật lazy bean initialization và giảm mức tối ưu JIT để Spring Boot
mở cổng sớm hơn trong giới hạn thời gian khởi động container của Vercel.

Vercel container là stateless Function, nên job `@Scheduled` có thể chạy lại
khi instance khác được tạo. Không dựa vào lịch chạy trên bản demo này cho xử lý
nghiệp vụ quan trọng. Giới hạn Hobby của Vercel áp dụng; khi hết quota miễn phí,
request/build có thể bị giới hạn cho tới kỳ quota tiếp theo.
