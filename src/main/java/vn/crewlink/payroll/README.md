# Payroll — thành phần lương bằng công thức, chạy lương theo kỳ, phiếu lương giải thích được

Triển khai M5 của PRD/ARD "Hệ thống Công – Lương tự động" (PY-01, PY-02, PY-03 phần theo thời gian/hệ số, PY-04 theo vị trí ở mức hồ sơ lương, PY-05, PY-06, ES-01 phần phiếu lương).

## I. Giới thiệu & nghiệp vụ

- Mỗi tenant tự khai báo **thành phần lương** (`payroll_components`): mã `snake_case`, tên, loại `EARNING` (cộng vào thu nhập), `DEDUCTION` (khấu trừ), `INFO` (chỉ hiển thị, ví dụ BHXH doanh nghiệp đóng).
- Mỗi thành phần có nhiều **phiên bản công thức** (`payroll_component_versions`) theo effective dating giống `salary`/`catalog`: đóng bản cũ rồi mở bản mới, exclusion constraint chặn chồng lấn. Kỳ lương dùng phiên bản hiệu lực tại **ngày cuối kỳ**, nên tính lại kỳ cũ vẫn ra đúng kết quả lịch sử.
- **Đầu vào lương chỉ là snapshot** (ADR-03): bảng công đã chốt của `attendance` (`attendance_month_lines`), mức lương hiệu lực của `salary` và tham số pháp lý của `catalog`. Tháng chưa chốt công → 409, không tính.
- Kỳ lương `DRAFT` tính lại được bất kỳ lúc nào (xóa phiếu cũ rồi tính lại trong một transaction; khóa advisory theo tenant/tháng chống chạy song song). Kỳ `LOCKED` bất biến. Khóa kỳ bị chặn khi còn phiếu `ERROR`.
- **Phiếu lương lỗi không làm hỏng cả kỳ**: lỗi công thức/thiếu tham số của một nhân viên được lưu thành phiếu `ERROR` kèm thông điệp, những nhân viên còn lại vẫn tính.
- Mỗi dòng phiếu lưu `formula`, `formula_version` và `inputs` (giá trị từng biến đã dùng) → giải thích được từng dòng (PY-06).
- So sánh kỳ trước (PY-05): với nhân viên có phiếu OK tháng trước, lưu `previous_net` và `variance_percent`; vượt `variance_threshold` (mặc định 20%, cấu hình khi chạy) thì `flagged = true`.
- Số tiền dùng `BigDecimal` (MathContext 28 chữ số, HALF_UP), mỗi giá trị thành phần làm tròn 2 chữ số thập phân; muốn làm tròn VND dùng `ROUND(...)` trong công thức.
- Nhân viên chỉ được tính khi đang `ACTIVE` và có hồ sơ lương hiệu lực cuối kỳ; số bị bỏ qua được báo trong `warnings`.

### DSL công thức (ADR-04)

Parser tự viết (`Formula`), **không** nhúng script engine: số, biến, `+ - * /`, so sánh `< > <= >= == !=` (trả 1/0), ngoặc, dấu âm và các hàm `MIN`, `MAX`, `ROUND(x[, n])`, `FLOOR`, `CEIL`, `ABS`, `IF(điều_kiện, a, b)`, `THUE_LUY_TIEN(thu_nhập_tính_thuế)` (biểu thuế lũy tiến từ `PERSONAL_INCOME_TAX_BRACKET`). Giới hạn 2000 ký tự, lồng tối đa 40 cấp.

Biến hệ thống (xem `GET /variables`): `luong_cb`, `phu_cap`, `cong_chuan`, `cong_thuc_te`, `gio_lam`, `ngay_giai_trinh`, `ngay_nghi_huong_luong`, `ngay_vang`, `gio_ot_thuong`, `gio_ot_nghi`, `gio_ot_le`, `gio_dem`, `phut_di_muon`, `phut_ve_som` (các biến công lấy từ cột tổng hợp của bảng công đã chốt, sinh bởi engine công ngày), `tl_bhxh_nv`, `tl_bhxh_dn` (hai biến sau chỉ có khi tenant đã nhập tham số pháp lý tương ứng). Công thức có thể tham chiếu mã thành phần khác; hệ thống sắp xếp topo và **từ chối vòng lặp/biến không tồn tại ngay khi lưu**.

Ví dụ: `luong_cb / cong_chuan * cong_thuc_te + luong_cb / (cong_chuan * 8) * gio_ot * he_so_ot` (`gio_ot`, `he_so_ot` là ví dụ; dùng `gio_ot_thuong/nghi/le`).

Bộ mẫu chuẩn gồm lương theo công (cộng ngày nghỉ hưởng lương), phụ cấp, OT 150/200/300%, phụ cấp đêm 30% và BHXH.

**Chưa làm (cố ý):** lương khoán/sản phẩm theo công đoạn, truy thu/truy lĩnh/tạm ứng/lương tháng 13, xuất file ngân hàng và BHXH (PY-07/08), chính sách gán theo nhóm/vị trí. Các mục này không hard-code; thêm biến đầu vào mới ở `PayrollRunService` khi có nguồn dữ liệu.

## II. Public API & event

**`FormulaChanged`** (root package): phát trong transaction tạo thành phần, thêm phiên bản công thức (kèm một event cho phiên bản cũ vừa đóng hiệu lực) và áp bộ mẫu chuẩn.
Payload: `tenantId, componentId, code, name, kind, sortOrder, versionId, version, formula, variables[], systemVariables[], effectiveFrom, effectiveTo, occurredAt`. `variables` là biến công thức
tham chiếu (mã thành phần khác hoặc biến hệ thống), `systemVariables` là phần do hệ thống cấp.

**`PayrollGraphSnapshot`** (root package): `formulas(tenantId)` trả mọi phiên bản công thức của công ty dạng `FormulaChanged` (cũ trước mới sau) và `lockedRunLineCounts(tenantId)` trả số dòng phiếu hợp lệ của từng kỳ đã khóa; dùng cho đối soát đồ thị theo tenant, không chứa số tiền.

**`PayrollLineageQuery`** (root package): `lines(tenantId, runId)` trả khóa các dòng phiếu lương hợp lệ của kỳ (`lineId`, `employeeId`, `componentCode`, `formulaVersion`) và cờ `usesAttendance` (dùng biến bảng công, tính bắc cầu giữa các dòng cùng phiếu); không trả số tiền, công thức hay giá trị đầu vào. Dùng cho truy vết (graph).

**Hồ sơ lương và tham số pháp lý đã dùng (#94).** Bảng `payroll_payslip_line_inputs (line_id, ref_type, ref_id, variable)` (migration `V71`, FK `ON DELETE CASCADE` tới dòng phiếu, chỉ mục ngược `(ref_type, ref_id)`) do `PayrollRunService` ghi khi tính kỳ: `ref_type` = `SALARY_RECORD` (biến `luong_cb`, `phu_cap`) hoặc `LEGAL_PARAMETER` (`tl_bhxh_nv`, `tl_bhxh_dn`, và hàm `THUE_LUY_TIEN` → các bậc thuế đã dùng); thành phần dùng kết quả thành phần khác kế thừa đầu vào của nó. Chỉ khóa tham chiếu và tên biến/hàm, không số tiền, không tỷ lệ. `PayrollLineageQuery.Line.inputs` trả `Input(type, id, variable, code, effectiveFrom, origin)`; kỳ khóa trước V71 không có bản ghi nên được dựng lại theo hồ sơ lương/tham số hiệu lực cuối kỳ và đánh dấu `origin = DERIVED` (khác `RECORDED`). `LineView` của API phiếu lương nay có `id`.

**`PayrollComponentOrder`** (root package): `evaluationOrder(tenantId, periodEnd)` trả mã thành phần theo thứ tự engine tính (phiên bản hiệu lực cuối kỳ). Cùng logic với chạy lương (`ComponentOrderService.resolve`), dùng để đối chiếu đồ thị công thức của module graph. Module graph chiếu thành `PayComponent`/`FormulaVersion`/`DEPENDS_ON` (xem Graph).

- `PayrollPermissions` (package gốc). Không có domain event phát ra; không module nào khác phụ thuộc payroll.
- Payroll **đọc** qua API công khai của module khác: `AttendanceMonthQuery` (attendance), `SalaryQuery` (salary), `LegalParameterQuery` (catalog), `EmployeeQuery` (employee, thêm `activeSummaries`/`summaries`). Phụ thuộc đã khai báo trong `ModuleDependencyValidator`.

## III. Triển khai nội bộ

- Migration `V39__create_payroll.sql`: `payroll_components`, `payroll_component_versions`, `payroll_runs` (unique tenant+năm+tháng), `payroll_payslips` (unique run+employee), `payroll_payslip_lines` (`inputs` JSONB).
- Aggregate: `PayComponent`, `PayComponentVersion`, `PayrollRun`, `Payslip`, `PayslipLine` đều extend `BaseEntity`.
- `ComponentService` (cấu hình/validate công thức, bộ mẫu chuẩn), `PayrollRunService` (tính, khóa, truy vấn), `Formula` (parser/evaluator/topo sort, thuần Java, test độc lập).

| Method | Path (`/api/payroll/tenants/{tenantId}`) | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/variables` | `PAYROLL_READ` | Danh sách biến hệ thống |
| GET | `/components` | `PAYROLL_READ` | Thành phần + lịch sử phiên bản |
| POST | `/components` | `PAYROLL_CONFIGURE` | `{code,name,kind,sortOrder,formula,effectiveFrom}` → 201; 400 công thức/biến sai/vòng lặp, 409 trùng mã |
| POST | `/components/{id}/versions` | `PAYROLL_CONFIGURE` | `{formula,effectiveFrom}`; ngày phải sau phiên bản hiện tại |
| POST | `/components/standard-template` | `PAYROLL_CONFIGURE` | `{effectiveFrom}`; chỉ khi tenant chưa có thành phần nào |
| GET | `/runs` | `PAYROLL_READ` | Danh sách kỳ lương + tổng |
| POST | `/runs` | `PAYROLL_RUN` | `{year,month,standardDays?=26,varianceThreshold?=20}` — tạo hoặc tính lại kỳ nháp; 409 chưa chốt công/đã khóa/chưa có thành phần |
| GET | `/runs/{runId}` | `PAYROLL_READ` | Tổng hợp kỳ |
| GET | `/runs/{runId}/payslips` | `PAYROLL_READ` | Danh sách phiếu, cờ chênh lệch |
| GET | `/runs/{runId}/payslips/{employeeId}` | `PAYROLL_READ` | Phiếu + dòng giải thích |
| POST | `/runs/{runId}/lock` | `PAYROLL_LOCK` | Khóa kỳ; 409 nếu còn phiếu lỗi |
| GET | `/me/payslips?year=` | `PAYSLIP_VIEW` | Phiếu của chính mình, chỉ kỳ đã khóa |

### Biến lấy từ chính sách theo cấp (issue #87)
Engine đọc chính sách hiệu lực của từng nhân viên **tại cuối kỳ** bằng `PolicyQuery.resolveAll` (nguồn Postgres, không phụ thuộc Neo4j; một lần phân giải theo lô cho cả kỳ, mỗi loại chính sách mà công thức hiệu lực thực sự dùng).
Quyết định thiết kế: thêm **biến hệ thống mới** thay vì thay tham số tenant; ánh xạ tường minh trong `PayrollVariables.POLICY` (tên biến → loại chính sách + khóa trong `value`), để phân tích tác động (#88) đọc cùng ánh xạ:

| Biến | Loại | Khóa trong `value` |
|---|---|---|
| `he_so_luong` | `SALARY` | `multiplier` |
| `he_so_ot_thuong` / `he_so_ot_nghi` / `he_so_ot_le` | `OVERTIME` | `weekdayMultiplier` / `restDayMultiplier` / `holidayMultiplier` |
| `phu_cap_chinh_sach` | `ALLOWANCE` | `amount` |

Không có chính sách hiệu lực (hoặc thiếu khóa) thì **biến vắng mặt** và phiếu của nhân viên đó là `ERROR` với thông báo nêu rõ loại chính sách và khóa; không mặc định ngầm vì sẽ đổi tiền lương mà không ai biết. Phiếu lương lưu **nguồn gốc** trong cột `payroll_payslips.policy_sources` (JSONB, `V70`): theo từng loại là `policyId, policyName, level (EMPLOYEE/POSITION/ORG_UNIT/TENANT), targetId, depth, assignmentId`; `GET /runs/{runId}/payslips/{employeeId}` trả thêm `policySources[]`.

## IV. Bảo mật

Quyền COMPANY theo tenant qua `DataScopeService.requireCompany`. `PAYROLL_READ/CONFIGURE/RUN`: ADMIN, HR; `PAYROLL_LOCK`: ADMIN (người duyệt cuối); `PAYSLIP_VIEW`: mọi vai trò nhưng chỉ thấy phiếu của nhân viên gắn với tài khoản (ID lấy từ JWT/grant, không từ client). Audit (`AuditTrail`) ghi tạo thành phần, thêm phiên bản, tính và khóa kỳ — chỉ tên trường, không ghi giá trị lương. Chưa mã hóa cột lương (ARD yêu cầu AES-256 theo tenant) và chưa có MFA riêng cho HR/kế toán.

## VI. Kiểm thử

- `payroll/internal/FormulaTest`: parser, độ ưu tiên, BigDecimal, hàm, đầu vào độc hại, vòng lặp (chạy không cần Docker).
- `payroll/PayrollIntegrationTest` (Testcontainers + JWT thật): validate công thức, bộ mẫu, thiếu tham số pháp lý → phiếu lỗi, tính đúng 9.668.000 từ bảng công 24 ngày + 1 ngày giải trình, version công thức theo ngày hiệu lực, cờ chênh lệch kỳ trước, khóa kỳ, xem phiếu cá nhân.
- `payroll/PayrollPolicyIntegrationTest`: lương theo chính sách ở từng cấp (công ty/đơn vị/đơn vị cha/vị trí/cá nhân) kèm nguồn gốc trong phiếu, `resolveAll` khớp 100% `resolve` (35 phép so sánh qua nhiều ngày/đầu mút), thiếu chính sách → chỉ phiếu đó lỗi, biến chính sách không bị đặt trùng tên.
- Chạy: `JAVA_HOME=... ./mvnw clean verify`.

## Báo cáo chi phí, BHXH và file chuyển khoản (XS-04, XS-05, PY-07)

- **Chi phí lương** (`PAYROLL_REPORT`: ADMIN, HR): gom phiếu `OK` của một kỳ theo đơn vị và công trình hiệu lực tại **ngày cuối kỳ** (cùng quy ước với bảng công). Tổng chi phí = tổng thu nhập + BHXH doanh nghiệp đóng. Phiếu `ERROR` không tính và được đếm riêng (`skippedErrors`). Kỳ nháp vẫn xem được (`runStatus` cho biết).
- **BHXH**: lấy hai dòng phiếu theo mã thành phần trong cài đặt `payroll.report.bhxh_employee_component` / `bhxh_employer_component` (mặc định khớp bộ mẫu chuẩn). Mức đóng lấy từ biến `luong_cb` trong `inputs` của dòng NLĐ; công thức không dùng biến này thì để trống. **Đây là bảng đối chiếu nội bộ, chưa phải mẫu nộp cơ quan BHXH**: hệ thống chưa lưu mã số BHXH, tỷ lệ đóng tách BHXH/BHYT/BHTN và mức trần đóng theo từng nhân viên.
- **File chuyển khoản** (`PAYROLL_EXPORT`: chỉ ADMIN, tách khỏi quyền xem vì chứa số tài khoản đã giải mã): chỉ kỳ `LOCKED`; lấy tài khoản chính chưa hủy từ `employee.PayoutAccountQuery`; loại nhân viên thực lĩnh ≤ 0 hoặc chưa có tài khoản chính và liệt kê trong `preview`. Số tiền làm tròn VND (HALF_UP), `roundingDifference` cho biết chênh so với tổng thực lĩnh. Tên người thụ hưởng viết hoa không dấu, nội dung `LUONG THANG MM/YYYY <mã NV>`. Có XLSX (số tài khoản lưu dạng chữ) và CSV UTF-8 BOM. Mỗi lần tải ghi audit `EXPORTED`. Mẫu cột là mẫu chung, **chưa theo định dạng riêng của một ngân hàng cụ thể**.
- Test: `PayrollReportIntegrationTest`.

## Phạm vi dữ liệu (issue #85)

`GET /runs/{id}/payslips` lọc theo nhân viên được xem trong tháng của kỳ; `GET /runs/{id}/payslips/{employeeId}` và `/employees/{id}/payslips` chặn nhân viên ngoài phạm vi (COMPANY, SELF hoặc cây tổ chức quản lý). Danh sách/tổng kỳ lương, báo cáo chi phí/BHXH và file chuyển khoản là số liệu toàn công ty nên vẫn yêu cầu COMPANY. Neo4j lỗi → 503. Xem README `iam`.
