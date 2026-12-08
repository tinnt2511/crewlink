# CrewLink — Hệ Thống Quản Trị & Kết Nối Nhân Sự

CrewLink được xây dựng theo kiến trúc **Modular Monolith** trên nền tảng **Spring Boot 4 / Java 25** (Backend) và **React / Vite / TypeScript** (Frontend).

## 🆕 Chạy lần đầu cho người mới

### 1. Chuẩn bị môi trường

Cần cài sẵn:

- Java 25
- Docker Desktop đang chạy
- Node.js 20+ và npm
- Git

Nếu máy dùng macOS với JDK Homebrew, cấu hình Java trước khi chạy backend:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

Backend và frontend nên nằm cạnh nhau:

```text
SDH/
├── crewlink/
└── crewlink-web/
```

### 2. Bật hạ tầng và khởi tạo backend

Từ thư mục `crewlink`:

```bash
make up
make run
```

Giữ terminal backend đang chạy. Lần khởi động đầu tiên sẽ tự chạy Flyway migration.
Mở terminal thứ hai tại thư mục `crewlink` và đồng bộ catalog quyền/cấu hình:

```bash
./crew upgrade
```

Nạp dữ liệu mẫu development sau khi migration hoàn tất:

```bash
./crew seed
```

Lệnh `seed` chạy các file seeder theo thứ tự `platform → organization → employee → iam → storage`.

### 3. Khởi chạy frontend

Mở terminal thứ ba:

```bash
cd ../crewlink-web
npm install
npm run dev
```

Mở [http://localhost:5173](http://localhost:5173). Backend chạy tại
[http://localhost:8088](http://localhost:8088), còn kiểm tra tình trạng ứng dụng tại
[http://localhost:8088/actuator/health](http://localhost:8088/actuator/health).

### 4. Tài khoản development

Sau khi chạy `./crew seed`, đăng nhập bằng:

```text
Số điện thoại: 0900000001
Mật khẩu: Admin@123456
```

Tài khoản này được seed cho role `ADMIN`. Không dùng mật khẩu này ở môi trường staging hoặc production.

### 5. Kiểm tra nhanh khi gặp lỗi

- `Connection refused` ở frontend: kiểm tra backend có đang nghe cổng `8088` không.
- Không thấy menu theo quyền: chạy lại `./crew upgrade`, sau đó đăng xuất/đăng nhập lại để phát hành JWT mới.
  Với `docker-compose.coolify.yml` và `docker-compose.backend.yml`, service `upgrade` chạy `crew upgrade` một lần mỗi lần deploy và `backend` chỉ khởi động sau khi nó thoát thành công; nếu deploy thất bại ở bước này, xem log service `upgrade`.
- Seed lỗi do bảng chưa có: chờ backend chạy xong migration rồi chạy lại `./crew seed`.
- Muốn dừng môi trường local: chạy `make down`.

---

## 🚀 Dành Cho Thành Viên Mới (Onboarding)

Khi thành viên mới pull source code về máy, có **2 cách sử dụng song song** tùy thói quen:

### 🌟 Cách 1: Sử dụng qua `make` (Mặc định có sẵn trên mọi máy macOS/Linux, không cần cài đặt gì)
```bash
make up                                              # Bật hạ tầng Docker
make run                                             # Chạy Backend (port 8088)
cd ../crewlink-web && npm run dev                   # Chạy Frontend (port 5173)
make seed                                            # Nạp dữ liệu mẫu vào DB
make migrate-create module=employee name=add_skills  # Tạo migration mới
make export module=employee                          # Export module thành file zip
```

---

### 🌟 Cách 2: Sử dụng CLI `crew` toàn cục
Để gõ trực tiếp `crew <command>` ở mọi nơi:
```bash
# 1. Chạy cài đặt 1 lần duy nhất sau khi pull code:
make setup
# (Hoặc: ./crew setup)

# 2. Sau đó sử dụng trực tiếp lệnh 'crew':
crew up
crew run
cd ../crewlink-web && npm run dev
crew seed
crew migrate:create employee add_skills
crew export employee
crew export-sql iam
```

---

## 📋 Bảng So Sánh Các Lệnh Hỗ Trợ

| Thao tác | Dùng với `crew` | Dùng với `make` |
| :--- | :--- | :--- |
| **Cài đặt CLI toàn cục** | `crew setup` | `make setup` |
| **Bật hạ tầng Docker** | `crew up` | `make up` |
| **Tắt hạ tầng Docker** | `crew down` | `make down` |
| **Chạy Backend** | `crew run` | `make run` |
| **Chạy Frontend** | `cd ../crewlink-web && npm run dev` | `cd ../crewlink-web && npm run dev` |
| **Chạy Integration Tests** | `crew test` | `make test` |
| **Tạo Migration theo module** | `crew migrate:create <module> <tên>` | `make migrate-create module=<module> name=<tên>` |
| **Chạy Migration** | `crew migrate` | `make migrate` |
| **Nạp dữ liệu mẫu (Seeder)** | `crew seed` | `make seed` |
| **Reset Database** | `crew reset` | `make reset` |
| **Export toàn bộ Module (zip)**| `crew export <module>` | `make export module=<module>` |
| **Gộp & Export SQL Migration** | `crew export-sql <module>` | `make export-sql module=<module>` |
| **Export Sơ đồ Kiến trúc** | `crew export-docs` | `make export-docs` |
| **Cài package Frontend** | `crew add <pkg>` (`--dev`) | `make add pkg=<pkg>` |
| **Gỡ package Frontend** | `crew remove <pkg>` | `make remove pkg=<pkg>` |
| **Tải Dependencies Backend** | `crew resolve` | `make resolve` |

---

## 📂 Cấu Trúc Dự Án

```
crewlink/
├── crew                      # CLI script chính
├── Makefile                  # Lệnh phát triển chuẩn POSIX
├── src/main/java/vn/crewlink/ # Backend Modular Monolith
│   ├── notification/         # Chuông, mail, push — SPI NotificationService
│   └── chat/                 # Chat 1-1: REST + WebSocket STOMP tại /ws, push qua notification
│   ├── post/                 # Posts (bảng tin) & Blogs (bài dài có duyệt), tag, bình luận, cảm xúc dùng chung
│   ├── roster/               # Kỹ năng, dây chuyền, ô ca, nguyện vọng đổi ca (nguồn dữ liệu của đồ thị)
│   ├── policy/               # Chính sách gán theo công ty/đơn vị/vị trí/cá nhân, hiệu lực theo ngày
│   └── graph/                # Truy vấn quan hệ trên Postgres: phạm vi cây tổ chức, người duyệt, gợi ý thay ca, truy vết lương
├── src/main/resources/vn/crewlink/{module}/db/migration/
└── docs/                     # Tài liệu thiết kế & sơ đồ kiến trúc

../crewlink-web/              # Frontend React/Vite/TypeScript (thư mục kế bên)
```

## Khai báo permissions/settings của CrewLink

Mỗi module có class `*Permissions`/`*Settings` riêng. Thêm khai báo trong class,
sau đó chạy `crew upgrade` (hoặc `./crew upgrade`, `make upgrade`) để chạy
migration và đồng bộ catalog vào DB.

[Hướng dẫn khai báo class, ví dụ và chính sách đồng bộ](src/main/java/vn/crewlink/platform/upgrade.md).

[Module Platform](src/main/java/vn/crewlink/platform/README.md) hợp nhất shared, setting và upgrade; lệnh `crew upgrade` tiếp tục sử dụng như trước.

Tài liệu backend chi tiết trước đây được lưu tại [docs/backend-reference.md](docs/backend-reference.md).

Hướng dẫn cấu hình backend demo cá nhân trên Vercel: [docs/vercel-backend.md](docs/vercel-backend.md).

Danh mục REST API tập trung nằm tại [docs/api-reference.md](docs/api-reference.md).
Khi backend đang chạy, có thể thử API trực tiếp tại
[Swagger UI](http://localhost:8088/swagger-ui.html) hoặc tải schema tại
[OpenAPI JSON](http://localhost:8088/v3/api-docs).

## Debug API và SQL ở local

### Kiểm tra backend có đang chạy

```bash
curl -i http://localhost:8088/actuator/health
```

Nếu frontend gọi qua Vite proxy, kiểm tra URL trong tab **Network** của trình
duyệt. Xem cả HTTP method, request URL, status code và response body. Lỗi `401`
thường là thiếu hoặc hết hạn JWT; lỗi `403` là token không có permission; lỗi
`404` có thể là sai path hoặc backend chưa khởi động lại sau khi thêm endpoint.

### Gọi API có xác thực

Đăng nhập để lấy access token:

```bash
TOKEN=$(curl -sS -X POST http://localhost:8088/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"phone":"0900000001","password":"Admin@123456"}' \
  | jq -r '.accessToken')
```

Gắn token vào request cần kiểm tra:

```bash
curl -i http://localhost:8088/api/employees \
  -H "Authorization: Bearer $TOKEN"
```

Có thể bỏ `| jq -r '.accessToken'` và xem response đăng nhập nếu muốn kiểm tra
format DTO thực tế trước khi gọi API tiếp theo.

### Cấu hình bắt buộc: `JWT_SECRET`

`crewlink.jwt.secret` **không có giá trị mặc định** — thiếu `JWT_SECRET` (hoặc ngắn hơn 32 ký tự) thì
app từ chối khởi động. Local dev dùng giá trị mẫu trong `.env.example`:

```bash
export JWT_SECRET=dev-only-change-me-0123456789abcdef0123456789abcdef
./mvnw spring-boot:run
```

Integration test tự cấp khoá riêng qua `AbstractIntegrationTest`. Ở môi trường thật phải đặt khoá ngẫu nhiên.

### Bật log SQL bằng biến môi trường

CrewLink mặc định không ghi SQL và giá trị bind ra log. Khi cần debug local,
khởi động backend với các biến sau:

```bash
export CREWLINK_SQL_LOG_LEVEL=DEBUG
export CREWLINK_SQL_BIND_LOG_LEVEL=TRACE
export CREWLINK_SQL_FORMAT=true
./mvnw spring-boot:run
```

Hoặc chạy một lần:

```bash
CREWLINK_SQL_LOG_LEVEL=DEBUG \
CREWLINK_SQL_BIND_LOG_LEVEL=TRACE \
CREWLINK_SQL_FORMAT=true \
./mvnw spring-boot:run
```

`CREWLINK_SQL_LOG_LEVEL=DEBUG` hiển thị câu SQL do Hibernate sinh ra.
`CREWLINK_SQL_BIND_LOG_LEVEL=TRACE` hiển thị giá trị tham số được bind vào dấu
`?`. `CREWLINK_SQL_FORMAT=true` chỉ định dạng SQL cho dễ đọc. Tắt lại bằng cách
đặt các biến về `WARN`, `OFF` và `false`.

Không bật bind log ở staging hoặc production vì log có thể chứa dữ liệu cá nhân,
token hoặc thông tin nghiệp vụ nhạy cảm.
