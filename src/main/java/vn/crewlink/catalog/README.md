# Catalog — CO-21, CO-22

Module `vn.crewlink.catalog` quản lý danh mục dùng chung và các tham số pháp
lý có hiệu lực theo ngày. Dữ liệu tách theo `tenant_id`; module nghiệp vụ khác
chỉ dùng public API tại root package, không import `catalog.internal`.

## CO-21: Danh mục dùng chung

`catalog_items` (migration `V19__create_common_catalog.sql`) có `id` UUIDv7
từ `BaseEntity`, `tenant_id` FK, `kind`, `code`, `name`, `active`, và các
trường đặc thù `holiday_date`, `shift_start`, `shift_end`. Bốn loại được hỗ
trợ: `CONTRACT_TYPE`, `LEAVE_TYPE`, `WORK_SHIFT`, `HOLIDAY`. Hợp đồng/nghỉ
không có ngày/giờ; ngày lễ bắt buộc có ngày; ca làm bắt buộc cả giờ bắt đầu
và kết thúc. DB CHECK lặp lại invariant của service. Mã duy nhất theo
`(tenant_id, kind, code)`, không đổi sau khi tạo; cập nhật tên, ngày/giờ và
trạng thái dùng `PUT`. `active=false` giữ mã để hồ sơ lịch sử còn tham chiếu
được. Bảng không seed các loại hợp đồng/nghỉ/ca/ngày lễ mặc định vì chúng có
thể khác theo doanh nghiệp.

| Method | Path | Quyền | Nội dung |
|---|---|---|---|
| GET | `/api/catalog/tenants/{tenantId}/items?kind=` | `CATALOG_READ` + COMPANY scope | Danh sách; `kind` tùy chọn. |
| GET | `/api/catalog/tenants/{tenantId}/items/{id}` | `CATALOG_READ` + COMPANY scope | Chi tiết. |
| POST | `/api/catalog/tenants/{tenantId}/items` | `CATALOG_WRITE` + COMPANY scope | Tạo; body `kind`, `code`, `name`, `active`, các trường đặc thù; trả 201. |
| PUT | `/api/catalog/tenants/{tenantId}/items/{id}` | `CATALOG_WRITE` + COMPANY scope | Cập nhật, giữ nguyên `kind`/`code`. |

`CatalogPermissions` cấp READ mặc định cho ADMIN/HR/MANAGER/EMPLOYEE, WRITE
cho ADMIN/HR. Đọc vẫn yêu cầu grant COMPANY phù hợp tenant; quyền JWT một
mình không cho phép xem tenant khác.

## CO-22: Tham số pháp lý theo thời gian

`legal_parameter_versions` (migration `V20__create_legal_parameters.sql`)
lưu `tenant_id`, `code`, `region_code`, khoảng bậc thuế, `value`, `unit`,
`effective_from`/`effective_to` theo quy ước `[from,to)`, `legal_reference`
và URL nguồn. Mỗi bản ghi extend `BaseEntity`. Các code được hỗ trợ:
`SOCIAL_INSURANCE_EMPLOYEE_RATE`, `SOCIAL_INSURANCE_EMPLOYER_RATE` (%),
`REGIONAL_MINIMUM_WAGE` (VND theo vùng), `PERSONAL_INCOME_TAX_BRACKET` (%
theo khoảng thu nhập). Giá trị **không được seed**: người quản trị phải nhập
từ văn bản đã được kiểm tra. Dữ liệu trống có nghĩa *chưa cấu hình*, không
được dùng số mặc định trong tính lương/thuế.

Phiên bản mới của cùng mã/vùng/bậc đóng phiên bản mở trước bằng
`saveAndFlush`, sau đó chèn bản mới trong một transaction. Exclusion
constraint ở PostgreSQL chặn khoảng hiệu lực trùng và bậc thuế chồng lấn
trong cùng thời điểm. Bản ghi cũ được giữ để đối soát theo năm; không có
endpoint sửa/xóa giá trị đã công bố. Query theo `atDate` chọn đúng phiên bản
ở ngày đó. `LegalParameterView` và `LegalParameterQuery.at(tenantId,date)`
ở root package là Java API công khai cho module nghiệp vụ sau này.

| Method | Path | Quyền | Nội dung |
|---|---|---|---|
| GET | `/api/catalog/tenants/{tenantId}/legal-parameters?atDate=YYYY-MM-DD` | `LEGAL_PARAMETER_READ` + COMPANY scope | Snapshot hiệu lực tại ngày. |
| GET | `/api/catalog/tenants/{tenantId}/legal-parameters/history` | `LEGAL_PARAMETER_READ` + COMPANY scope | Toàn bộ phiên bản. |
| POST | `/api/catalog/tenants/{tenantId}/legal-parameters` | `LEGAL_PARAMETER_WRITE` + COMPANY scope | Công bố phiên bản cùng căn cứ/URL; trả 201. |

`CatalogPermissions` cấp cả hai quyền pháp lý cho ADMIN/HR. Chạy
`./crew upgrade` trên DB hiện có để nạp migration và đồng bộ quyền. JWT
thiếu trả 401, permission/scope thiếu trả 403, ID không có trả 404, payload
sai trả 400, mã trùng/khoảng hiệu lực chồng lấn trả 409.

`CatalogIntegrationTest` dùng JWT thật, PostgreSQL Testcontainers để kiểm tra
CRUD catalog, dữ liệu typed, đổi phiên bản, truy vấn năm cũ/năm mới, chặn
chồng lấn bậc thuế và lỗi. Module không phát domain event hay đồng bộ Neo4j:
đây là nguồn tham chiếu PostgreSQL. Chạy
`JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`
để kiểm tra thêm `ModularityTests` và các projector hiện có.

## HolidayQuery

`HolidayQuery.dates(tenantId, from, to)` (public) trả các ngày lễ `active` trong danh mục để engine công ngày xếp ngày `HOLIDAY`. Đổi danh mục ngày lễ không tự kích hoạt tính lại công.
