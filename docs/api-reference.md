# CrewLink API reference

Tài liệu này mô tả các REST API đang có trong backend CrewLink. Base URL local là
`http://localhost:8088`. Các endpoint không nằm trong nhóm public đều yêu cầu
JWT trong header:

Swagger UI tương tác có sẵn tại [http://localhost:8088/swagger-ui.html](http://localhost:8088/swagger-ui.html),
còn OpenAPI JSON tại [http://localhost:8088/v3/api-docs](http://localhost:8088/v3/api-docs).
Trong Swagger UI, chọn **Authorize**, nhập `Bearer <accessToken>` rồi thử request.

```http
Authorization: Bearer <accessToken>
```

`{tenantId}` là UUID của công ty. Riêng các endpoint workflow dùng
`{tenantRef}` và chấp nhận UUID hoặc mã công ty, ví dụ `CL-CORP`.

## Đăng nhập và lỗi

### Đăng nhập

```http
POST /api/auth/login
Content-Type: application/json
```

```json
{
  "phone": "0900000001",
  "password": "Admin@123456"
}
```

Đăng nhập thành công trả `200` với `accessToken` và `refreshToken`. Nếu tài
khoản bật MFA, trả `202` với thông tin challenge và gọi tiếp
`POST /api/auth/2fa/verify`.

### Refresh và logout

```http
POST /api/auth/refresh
POST /api/auth/logout
Content-Type: application/json
```

```json
{ "refreshToken": "<refresh-token>" }
```

`refresh` trả cặp token mới; `logout` trả `204`.

### Format lỗi

Lỗi API dùng RFC 7807 `ProblemDetail`:

```json
{
  "type": "about:blank",
  "title": "Forbidden",
  "status": 403,
  "detail": "Access Denied",
  "instance": "/api/employees"
}
```

Các mã thường gặp: `400` dữ liệu không hợp lệ, `401` thiếu/sai JWT, `403` thiếu
permission, `404` không tìm thấy tài nguyên, `409` xung đột nghiệp vụ.

## IAM và cấu hình

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| GET | `/api/auth/2fa/status` | Đã đăng nhập | — |
| POST | `/api/auth/2fa/setup` | Đã đăng nhập | `MfaSetupRequest` |
| POST | `/api/auth/2fa/confirm` | Đã đăng nhập | `MfaCodeRequest` |
| POST | `/api/auth/2fa/verify` | Public sau challenge | `MfaVerifyRequest` |
| POST | `/api/auth/2fa/disable` | Đã đăng nhập | `MfaDisableRequest` |
| GET | `/api/auth/sso/config` | Public | — |
| POST | `/api/auth/sso/links` | `IAM_SSO_LINK` | `SsoLinkRequest` |
| POST | `/api/auth/sso/exchange` | Public sau callback | `SsoExchangeRequest` |
| GET | `/api/iam/admin/scopes?permission=...` | Đã đăng nhập | — |
| GET | `/api/iam/admin/users` | `IAM_ADMIN` | — |
| POST | `/api/iam/admin/users` | `IAM_ADMIN` | `{employeeId, phone, password}` |
| PUT | `/api/iam/admin/users/{id}/status` | `IAM_ADMIN` | `{status}` |
| GET | `/api/iam/admin/roles` | `IAM_ADMIN` | — |
| POST | `/api/iam/admin/roles` | `IAM_ADMIN` | `{code, name}` |
| GET | `/api/iam/admin/permissions` | `IAM_ADMIN` | — |
| GET | `/api/iam/admin/users/{userId}/assignments` | `IAM_ADMIN` | — |
| POST | `/api/iam/admin/users/{userId}/assignments` | `IAM_ADMIN` | `{roleId, scopeType, scopeId, validFrom}` |
| DELETE | `/api/iam/admin/users/{userId}/assignments/{assignmentId}` | `IAM_ADMIN` | — |
| GET | `/api/settings/me?tenantId={uuid}` | Đã đăng nhập | — |
| PUT | `/api/settings/me` | Đã đăng nhập | `{key, value}` |
| GET | `/api/settings/tenant?tenantId={uuid}` | `ORG_UNIT_READ` hoặc `EMPLOYEE_READ` | — |
| PUT | `/api/settings/tenant` | `ORG_UNIT_WRITE` hoặc `EMPLOYEE_ASSIGNMENT_WRITE` | `{tenantId, key, value}` |

`scopeType` nhận `SELF`, `ORG_UNIT`, `WORK_SITE` hoặc `COMPANY`. Scope khác
`COMPANY` bắt buộc có `scopeId`. Khi thêm permission mới, hệ thống luôn gán
permission đó cho role `ADMIN` sau khi chạy `./crew upgrade`.

## Organization

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| GET | `/api/organizations/tenants` | `ORG_UNIT_READ` | — |
| GET | `/api/organizations/tenants/{id}` | `ORG_UNIT_READ` | — |
| POST | `/api/organizations/tenants` | `ORG_UNIT_WRITE` | `CreateTenantRequest` |
| PUT | `/api/organizations/tenants/{id}` | `ORG_UNIT_WRITE` | `UpdateTenantRequest` |
| GET | `/api/organizations/units?tenantId={uuid}` | `ORG_UNIT_READ` | — |
| GET | `/api/organizations/units/tree?tenantId={uuid}&atDate=YYYY-MM-DD` | `ORG_UNIT_READ` | — |
| GET | `/api/organizations/units/{id}/versions` | `ORG_UNIT_READ` | — |
| POST | `/api/organizations/units` | `ORG_UNIT_WRITE` | `CreateOrgUnitRequest` |
| POST | `/api/organizations/units/{id}/version` | `ORG_UNIT_WRITE` | `UpdateOrgUnitVersionRequest` |
| GET | `/api/organizations/worksites?tenantId={uuid}` | `WORKSITE_READ` | — |
| GET | `/api/organizations/worksites/{id}` | `WORKSITE_READ` | — |
| POST | `/api/organizations/worksites` | `WORKSITE_WRITE` | `CreateWorkSiteRequest` |
| PUT | `/api/organizations/worksites/{id}` | `WORKSITE_WRITE` | `UpdateWorkSiteRequest` |

Các tham số ngày dùng định dạng ISO `YYYY-MM-DD`. Org unit version dùng
effective dating; bản ghi đang hiệu lực không được chồng lấn thời gian.

## Employee

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| GET | `/api/employees?tenantId={uuid}&keyword=...&status=...` | `EMPLOYEE_READ` | — |
| GET | `/api/employees/{id}` | `EMPLOYEE_READ` | — |
| POST | `/api/employees` | `EMPLOYEE_WRITE` | `CreateEmployeeRequest` |
| PUT | `/api/employees/{id}` | `EMPLOYEE_WRITE` | `UpdateEmployeeRequest` |
| GET | `/api/employees/{id}/social-profile` | `EMPLOYEE_SOCIAL_READ` | — |
| GET | `/api/employees/{id}/social-visibility` | `EMPLOYEE_WRITE` | — |
| PUT | `/api/employees/{id}/social-visibility` | `EMPLOYEE_WRITE` | `SocialVisibilityRequest` |
| GET | `/api/employees/positions?orgUnitId={uuid}` | `EMPLOYEE_READ` | — |
| GET | `/api/employees/positions/{id}` | `EMPLOYEE_READ` | — |
| POST | `/api/employees/positions` | `EMPLOYEE_WRITE` | `CreatePositionRequest` |
| PUT | `/api/employees/positions/{id}` | `EMPLOYEE_WRITE` | `UpdatePositionRequest` |
| DELETE | `/api/employees/positions/{id}` | `EMPLOYEE_WRITE` | — |
| GET | `/api/employees/positions/{id}/staffing?atDate=...` | `EMPLOYEE_READ` | — |
| GET | `/api/employees/positions/staffing?orgUnitId=...&atDate=...` | `EMPLOYEE_READ` | Định biên của mọi vị trí đọc được trong một lần gọi |
| GET | `/api/employees/positions/job-levels` | `EMPLOYEE_READ` | — |
| POST | `/api/employees/positions/job-levels` | `EMPLOYEE_WRITE` | `JobLevelRequest` |
| PUT | `/api/employees/positions/job-levels/{id}` | `EMPLOYEE_WRITE` | `JobLevelRequest` |
| DELETE | `/api/employees/positions/job-levels/{id}` | `EMPLOYEE_WRITE` | — |
| POST | `/api/employees/{employeeId}/assignments` | `EMPLOYEE_ASSIGNMENT_WRITE` | `ReassignEmployeeRequest` |
| GET | `/api/employees/{employeeId}/assignments?from=...&to=...` | `EMPLOYEE_ASSIGNMENT_READ` | — |
| GET | `/api/employees/{employeeId}/bank-accounts` | `EMPLOYEE_BANK_ACCOUNT_READ` | — |
| GET | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_READ` | — |
| POST | `/api/employees/{employeeId}/bank-accounts` | `EMPLOYEE_BANK_ACCOUNT_WRITE` | `CreateBankAccountRequest` |
| PUT | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_WRITE` | `UpdateBankAccountRequest` |
| PUT | `/api/employees/{employeeId}/bank-accounts/{id}/primary` | `EMPLOYEE_BANK_ACCOUNT_WRITE` | — |
| DELETE | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_WRITE` | — |
| GET | `/api/employees/{employeeId}/dependents?atDate=...` | `EMPLOYEE_READ` | — |
| GET | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_READ` | — |
| POST | `/api/employees/{employeeId}/dependents` | `EMPLOYEE_WRITE` | `DependentRequest` |
| PUT | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_WRITE` | `DependentRequest` |
| DELETE | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_WRITE` | — |
| GET | `/api/employees/{employeeId}/emergency-contacts` | `EMPLOYEE_EMERGENCY_CONTACT_READ` | — |
| GET | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_READ` | — |
| POST | `/api/employees/{employeeId}/emergency-contacts` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` | `EmergencyContactRequest` |
| PUT | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` | `EmergencyContactRequest` |
| PUT | `/api/employees/{employeeId}/emergency-contacts/{id}/primary` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` | — |
| DELETE | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` | — |

Các API `DELETE` hiện archive dữ liệu thay vì xóa vật lý ở các aggregate có
lịch sử. `POST /assignments` đóng assignment hiện tại rồi tạo assignment mới.

## Attendance và leave

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| POST | `/api/attendance/tenants/{tenantId}/shifts` | `ATTENDANCE_CONFIGURE` | `ShiftRequest` |
| GET | `/api/attendance/tenants/{tenantId}/shifts` | `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/schedules` | `ATTENDANCE_CONFIGURE` | `ScheduleRequest` |
| GET | `/api/attendance/tenants/{tenantId}/schedules?employeeId={uuid}&from=...&to=...` | `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/punches/gps` | `ATTENDANCE_PUNCH` | `GpsPunchRequest` |
| GET | `/api/attendance/tenants/{tenantId}/punches?employeeId={uuid}&from=...&to=...` | `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/explanations` | `ATTENDANCE_PUNCH` | `ExplanationRequest` |
| GET | `/api/attendance/tenants/{tenantId}/explanations?from=...&to=...` | `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/punches/manual` | `ATTENDANCE_ADJUST` | `ManualPunchRequest {employeeId, direction, occurredAt, reason}` |
| POST | `/api/attendance/tenants/{tenantId}/punches/{punchId}/correct` | `ATTENDANCE_ADJUST` | `{direction?, occurredAt, reason}` |
| POST | `/api/attendance/tenants/{tenantId}/punches/{punchId}/void` | `ATTENDANCE_ADJUST` | `{reason}` |
| GET | `/api/attendance/tenants/{tenantId}/punch-adjustments?employeeId=&from=&to=` | `ATTENDANCE_ADJUST` | — |
| GET / POST | `/api/attendance/tenants/{tenantId}/worksites/{siteId}/wifi` | `ATTENDANCE_CONFIGURE` | `{bssid, ssid?}` |
| DELETE | `/api/attendance/tenants/{tenantId}/wifi/{id}` | `ATTENDANCE_CONFIGURE` | — |
| POST | `/api/attendance/tenants/{tenantId}/punches/wifi` | `ATTENDANCE_PUNCH` | `{eventId, direction, bssid}` |
| POST | `/api/attendance/tenants/{tenantId}/punches/qr` | `ATTENDANCE_PUNCH` | `{token, eventId, direction}` |
| GET / POST | `/api/attendance/tenants/{tenantId}/kiosks` | `ATTENDANCE_CONFIGURE` | `{name, workSiteId}` (key trả một lần) |
| PUT | `/api/attendance/tenants/{tenantId}/kiosks/{id}` | `ATTENDANCE_CONFIGURE` | `{name, enabled}` |
| POST | `/api/attendance/tenants/{tenantId}/kiosks/{id}/rotate-key` | `ATTENDANCE_CONFIGURE` | — |
| GET | `/api/kiosk/qr` | không JWT, header `X-Kiosk-Key` | — |
| POST | `/api/attendance/tenants/{tenantId}/month-closures` | `ATTENDANCE_CLOSE` | `CloseMonthRequest` |
| GET | `/api/attendance/tenants/{tenantId}/month-closures/{year}/{month}/lines` | `ATTENDANCE_READ` | — |
| GET | `/api/attendance/tenants/{tenantId}/daily?employeeId={uuid}&from=...&to=...` | `ATTENDANCE_READ` | — |
| GET | `/api/attendance/tenants/{tenantId}/anomalies?from=...&to=...` | `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/daily/recalculate` | `ATTENDANCE_CONFIGURE` | `RecalculateRequest {from, to, employeeId?}` |
| GET | `/api/attendance/tenants/{tenantId}/reviews?year=&month=` | `ATTENDANCE_CONFIRM` hoặc `ATTENDANCE_READ` | — |
| GET | `/api/attendance/tenants/{tenantId}/reviews/{orgUnitId}/{year}/{month}/timesheet` | `ATTENDANCE_CONFIRM` hoặc `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/reviews/{orgUnitId}/{year}/{month}/team-confirm` | `ATTENDANCE_CONFIRM` (trưởng đơn vị) | `{onBehalfReason?}` |
| POST | `/api/attendance/tenants/{tenantId}/reviews/{orgUnitId}/{year}/{month}/manager-confirm` | `ATTENDANCE_CONFIRM` (quản lý cấp trên) | `{onBehalfReason?}` |
| POST | `/api/attendance/tenants/{tenantId}/reviews/{orgUnitId}/{year}/{month}/return` | `ATTENDANCE_CONFIRM` | `{reason}` |
| POST | `/api/attendance/tenants/{tenantId}/disputes` | `ATTENDANCE_PUNCH` | `{workDate, reason}` |
| GET | `/api/attendance/tenants/{tenantId}/disputes?year=&month=` | `ATTENDANCE_PUNCH` hoặc `ATTENDANCE_READ` | — |
| POST | `/api/attendance/tenants/{tenantId}/disputes/{id}/resolve` | `ATTENDANCE_CONFIRM` | `{outcome: ACCEPTED|REJECTED, note}` |
| GET | `/api/notifications/me?tenantId=&status=&page=&size=` | JWT | — |
| GET | `/api/notifications/me/unread-count?tenantId=` | JWT | — |
| POST | `/api/notifications/me/{historyId}/read?tenantId=` | JWT | — |
| POST | `/api/notifications/me/read-all?tenantId=` | JWT | — |
| GET / PUT | `/api/notifications/me/preferences?tenantId=` | JWT | `{inAppEnabled?, mailEnabled, pushEnabled}` |
| POST / DELETE | `/api/notifications/me/push-tokens` | JWT | `PushTokenRequest` |
| POST | `/api/leave/tenants/{tenantId}/requests` | `LEAVE_REQUEST` | `SubmitLeaveRequest` |
| GET | `/api/leave/tenants/{tenantId}/employees/{employeeId}/requests?year=2026` | `LEAVE_READ` | — |
| GET | `/api/leave/tenants/{tenantId}/employees/{employeeId}/balance?year=2026` | `LEAVE_READ` | — |

`from` và `to` là ngày ISO, khoảng thời gian được xử lý theo timezone cấu hình
của công ty khi API đi qua integration export.

## Catalog, hợp đồng, lương và ký số

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| GET | `/api/catalog/tenants/{tenantId}/items?kind=...` | `CATALOG_READ` | — |
| GET | `/api/catalog/tenants/{tenantId}/items/{id}` | `CATALOG_READ` | — |
| POST | `/api/catalog/tenants/{tenantId}/items` | `CATALOG_WRITE` | `CatalogItemRequest` |
| PUT | `/api/catalog/tenants/{tenantId}/items/{id}` | `CATALOG_WRITE` | `CatalogItemRequest` |
| GET | `/api/catalog/tenants/{tenantId}/legal-parameters?atDate=YYYY-MM-DD` | `LEGAL_PARAMETER_READ` | — |
| GET | `/api/catalog/tenants/{tenantId}/legal-parameters/history` | `LEGAL_PARAMETER_READ` | — |
| POST | `/api/catalog/tenants/{tenantId}/legal-parameters` | `LEGAL_PARAMETER_WRITE` | `LegalParameterRequest` |
| GET | `/api/contracts/tenants/{tenantId}/templates` | `CONTRACT_READ` | — |
| POST | `/api/contracts/tenants/{tenantId}/templates` | `CONTRACT_WRITE` | `TemplateRequest` |
| POST | `/api/contracts/tenants/{tenantId}/documents` | `CONTRACT_WRITE` | `ContractRequest` |
| GET | `/api/contracts/tenants/{tenantId}/documents/{id}` | `CONTRACT_READ` | — |
| GET | `/api/contracts/tenants/{tenantId}/documents?employeeId={uuid}` | `CONTRACT_READ` | — |
| POST | `/api/contracts/tenants/{tenantId}/documents/{id}/signature-requests` | `CONTRACT_WRITE` | `{signerUserId}` |
| GET | `/api/contracts/tenants/{tenantId}/expiry-alerts` | `CONTRACT_READ` | — |
| GET | `/api/salary/tenants/{tenantId}/employees/{employeeId}/history` | `SALARY_READ` | — |
| POST | `/api/salary/tenants/{tenantId}/employees/{employeeId}/history` | `SALARY_WRITE` | `{baseSalary, allowance, currency, effectiveFrom, reason}` |
| GET | `/api/payroll/tenants/{tenantId}/variables` | `PAYROLL_READ` | — |
| GET | `/api/payroll/tenants/{tenantId}/components` | `PAYROLL_READ` | — |
| POST | `/api/payroll/tenants/{tenantId}/components` | `PAYROLL_CONFIGURE` | `{code, name, kind, sortOrder, formula, effectiveFrom}` |
| POST | `/api/payroll/tenants/{tenantId}/components/{id}/versions` | `PAYROLL_CONFIGURE` | `{formula, effectiveFrom}` |
| POST | `/api/payroll/tenants/{tenantId}/components/standard-template` | `PAYROLL_CONFIGURE` | `{effectiveFrom}` |
| GET | `/api/payroll/tenants/{tenantId}/runs` | `PAYROLL_READ` | — |
| POST | `/api/payroll/tenants/{tenantId}/runs` | `PAYROLL_RUN` | `{year, month, standardDays?, varianceThreshold?}` |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}` | `PAYROLL_READ` | — |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/payslips` | `PAYROLL_READ` | — |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/payslips/{employeeId}` | `PAYROLL_READ` | — |
| POST | `/api/payroll/tenants/{tenantId}/runs/{runId}/lock` | `PAYROLL_LOCK` | — |
| GET | `/api/payroll/tenants/{tenantId}/me/payslips?year=2026` | `PAYSLIP_VIEW` | — |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/reports/cost` (+ `/export` XLSX) | `PAYROLL_REPORT` | Chi phí lương theo đơn vị và công trình |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/reports/bhxh` (+ `/export` XLSX) | `PAYROLL_REPORT` | BHXH người lao động và doanh nghiệp theo nhân viên |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/bank-file/preview` | `PAYROLL_EXPORT` | Số dòng chi, tổng tiền, người bị loại (không có số tài khoản) |
| GET | `/api/payroll/tenants/{tenantId}/runs/{runId}/bank-file?format=xlsx\|csv` | `PAYROLL_EXPORT` | File chuyển khoản; chỉ kỳ `LOCKED`, ghi audit `EXPORTED` |
| GET | `/api/employees/tenants/{tenantId}/reports/workforce?from=&to=` (+ `/export` XLSX) | `EMPLOYEE_REPORT` | Biến động, nghỉ việc, cơ cấu nhân sự |
| GET | `/api/signatures/tenants/{tenantId}/requests/{id}` | `SIGNATURE_READ` | — |
| POST | `/api/signatures/tenants/{tenantId}/requests/{id}/poll` | `SIGNATURE_REQUEST` | — |

Nhà cung cấp CA chưa được chốt. Module signature hiện cung cấp contract và
polling adapter; không tự tạo chữ ký pháp lý khi chưa cấu hình provider.

## Workflow phê duyệt

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| GET | `/api/workflow/tenants/{tenantRef}/flows` | `WORKFLOW_READ` | — |
| GET | `/api/workflow/tenants/{tenantRef}/flows/{id}` | `WORKFLOW_READ` | — |
| POST | `/api/workflow/tenants/{tenantRef}/flows` | `WORKFLOW_CONFIGURE` | `FlowRequest` |
| PUT | `/api/workflow/tenants/{tenantRef}/flows/{id}/activate` | `WORKFLOW_CONFIGURE` | `ActivateFlowRequest` |
| GET | `/api/workflow/tenants/{tenantRef}/requests` | `WORKFLOW_READ` | — |
| GET | `/api/workflow/tenants/{tenantRef}/requests/{id}` | `WORKFLOW_READ` | — |
| GET | `/api/workflow/tenants/{tenantRef}/requests/{id}/history` | `WORKFLOW_READ` | — |
| POST | `/api/workflow/tenants/{tenantRef}/requests` | `WORKFLOW_SUBMIT` | `{documentType, documentId}` |
| POST | `/api/workflow/tenants/{tenantRef}/requests/{id}/decisions` | `WORKFLOW_APPROVE` | `DecisionRequest` |
| GET | `/api/workflow/tenants/{tenantRef}/delegations` | `WORKFLOW_DELEGATE` | — |
| POST | `/api/workflow/tenants/{tenantRef}/delegations` | `WORKFLOW_DELEGATE` | `DelegationRequest` |
| DELETE | `/api/workflow/tenants/{tenantRef}/delegations/{id}` | `WORKFLOW_DELEGATE` | — |

Ví dụ dùng mã tenant:

```bash
curl -H "Authorization: Bearer $TOKEN" \
  http://localhost:8088/api/workflow/tenants/CL-CORP/flows
```

## Storage và media

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| POST | `/api/storage/files/upload` | `STORAGE_WRITE` | multipart `file`, `tenantId`, `category`, `accessType` |
| POST | `/api/storage/files/{fileId}/binding` | `STORAGE_WRITE` | `{tenantId, ownerModule, ownerRecordId}` |
| GET | `/api/storage/files/public/{fileId}` | Public nếu `PUBLIC_READ` | — |
| GET | `/api/storage/files/public/{fileId}/thumbnail` | Public nếu `PUBLIC_READ` | — |
| GET | `/api/storage/files/{fileId}` | `STORAGE_READ` | — |
| GET | `/api/storage/files/signed/{fileId}?expires=...&signature=...` | Signed URL | — |
| GET | `/api/storage/files/{fileId}/signed-url?ttlMinutes=60` | `STORAGE_READ` | — |
| DELETE | `/api/storage/files/{fileId}` | `STORAGE_WRITE` | — |

`accessType` nhận `PUBLIC_READ`, `PROTECTED` hoặc `PRIVATE_SIGNED`; `category`
nhận các giá trị trong enum `FileCategory`. Signed URL có TTL tối đa 60 phút.
Các endpoint trả file dùng `Content-Type` của file và `Content-Disposition`.

Upload ví dụ:

```bash
curl -X POST http://localhost:8088/api/storage/files/upload \
  -H "Authorization: Bearer $TOKEN" \
  -F tenantId="$TENANT_ID" \
  -F category=DOCUMENT \
  -F accessType=PRIVATE_SIGNED \
  -F file=@./contract.pdf
```

## Integration, webhook và audit

| Method | Endpoint | Quyền | Body / tham số |
|---|---|---|---|
| POST | `/api/integrations/tenants/{tenantId}/attendance/events` | `INTEGRATION_INGEST` | `{employeeId, workSiteId, source, direction, externalEventId, occurredAt, latitude, longitude}` |
| POST | `/api/integrations/tenants/{tenantId}/attendance/import` | `INTEGRATION_INGEST` | multipart `file` Excel |
| GET / POST | `/api/integrations/tenants/{tenantId}/zk/devices` | `INTEGRATION_MANAGE` | `{serialNumber, name, workSiteId, directionMode: STATUS|AUTO_TOGGLE, timezone?, allowedIps?}` |
| PUT | `/api/integrations/tenants/{tenantId}/zk/devices/{id}` | `INTEGRATION_MANAGE` | `{name, directionMode, timezone?, allowedIps?, enabled}` |
| GET / POST | `/api/integrations/tenants/{tenantId}/zk/pins` | `INTEGRATION_INGEST` | `{pin, employeeId}` |
| DELETE | `/api/integrations/tenants/{tenantId}/zk/pins/{pin}` | `INTEGRATION_INGEST` | — |
| GET | `/api/integrations/tenants/{tenantId}/zk/events?from=&to=&result=` | `INTEGRATION_INGEST` | — |
| POST | `/api/integrations/tenants/{tenantId}/zk/events/reprocess` | `INTEGRATION_INGEST` | — |
| GET / POST | `/iclock/cdata`, `/iclock/getrequest`, `/iclock/devicecmd` | không JWT (máy ZKTeco; SN đã đăng ký + IP cho phép) | giao thức ADMS, `text/plain` |
| GET | `/api/integrations/tenants/{tenantId}/attendance/export?from=...&to=...` | `INTEGRATION_EXPORT` | — |
| POST | `/api/integrations/tenants/{tenantId}/webhooks` | `INTEGRATION_MANAGE` | `RegisterWebhook` |
| GET | `/api/integrations/tenants/{tenantId}/webhooks` | `INTEGRATION_MANAGE` | — |
| PUT | `/api/integrations/tenants/{tenantId}/webhooks/{id}/disable` | `INTEGRATION_MANAGE` | — |
| GET | `/api/integrations/tenants/{tenantId}/webhooks/{id}/deliveries` | `INTEGRATION_MANAGE` | — |
| GET | `/api/audit/tenants/{tenantId}/records/{type}/{id}` | `AUDIT_READ` | — |
| GET | `/api/audit/tenants/{tenantId}/records` | `AUDIT_READ` | `type`, `action`, `actorUserId`, `from`, `to`, `page`, `size` |

Audit mặc định `page=0`, `size=50`, giới hạn `size` tối đa 200. Response tìm kiếm
gồm `items`, `totalElements`, `page`, `size`.

## Chat 1-1

Chỉ cần JWT hợp lệ, không cần permission — mọi tài khoản đăng nhập được đều chat được. Người ngoài hội thoại
nhận `404` (không phải `403`).

| Method | Endpoint | Body / tham số |
|---|---|---|
| GET | `/api/chat/contacts` | `q` (tìm theo tên, không dấu), `page`, `size` (≤ 50) — danh bạ đồng nghiệp cùng công ty |
| GET | `/api/chat/conversations` | — |
| POST | `/api/chat/conversations` | `{otherUserId}` — mở hoặc tạo hội thoại |
| GET | `/api/chat/conversations/{id}/messages` | `before` (messageId), `limit` (1..100, mặc định 30) |
| GET | `/api/chat/conversations/{id}/messages/search` | `q` |
| POST | `/api/chat/conversations/{id}/messages` | `{content, type?, clientMsgId?}` → `201` |
| POST | `/api/chat/conversations/{id}/attachments` | multipart `file` (≤ 10 MB; ảnh jpg/png/gif/webp, pdf, doc(x), xls(x), ppt(x), txt, csv, zip), `caption?`, `clientMsgId?` → `201` |
| GET | `/api/chat/messages/{messageId}/attachment` | — → `{url, expiresAt, ...}` signed URL 10 phút, chỉ thành viên hội thoại |
| POST | `/api/chat/conversations/{id}/read` | `{messageId}` → `204` |
| POST | `/api/chat/conversations/{id}/hide` | — → `204` |
| POST | `/api/chat/messages/{messageId}/recall` | — (chỉ người gửi, trong 24 giờ) |

Realtime qua WebSocket STOMP tại `ws://localhost:8088/ws`: gửi header
`Authorization: Bearer <accessToken>` trong khung CONNECT, gửi lên
`/app/chat.send|read|typing|recall`, nhận ở `/user/queue/chat.messages|recalled|read|typing|errors`.
Chi tiết payload ở [Chat README](../src/main/java/vn/crewlink/chat/README.md).

## Posts & Blogs nội bộ

Chỉ thành viên công ty (phạm vi `COMPANY` trên tenant hoặc nhân viên của tenant) dùng được; người ngoài công ty
nhận `403`. Post có `visibility` `COMPANY` / `GROUP` (đơn vị tổ chức, gồm cả đơn vị con) / `PRIVATE`; blog chỉ có
`COMPANY` (mọi thành viên công ty) / `PUBLIC` (thêm người ngoài đọc không cần đăng nhập qua API công khai bên dưới).
Không được xem thì `404`. Bình luận và cảm xúc dùng chung cho post và blog, cần `CONTENT_INTERACT`. Chi tiết quy tắc, vòng đời
blog và DTO ở [Post README](../src/main/java/vn/crewlink/post/README.md).

**Posts** — base path `/api/posts/tenants/{tenantId}`

| Method | Endpoint | Permission | Body / tham số |
|---|---|---|---|
| GET | `/posts` | `POST_READ` | `before`, `limit` (1..50), `groupId`, `authorId`, `tag` → `{items, nextBefore}` |
| GET | `/posts/pinned` | `POST_READ` | — |
| GET | `/posts/{postId}` | `POST_READ` | — |
| POST | `/posts` | `POST_CREATE` | `{content (≤ 5000, mention @[userId]), visibility?, groupId?, tags? (≤ 10)}` → `201` |
| PUT | `/posts/{postId}` | `POST_UPDATE_OWN` | như trên — chỉ tác giả |
| DELETE | `/posts/{postId}` | `POST_DELETE_OWN` / `POST_MODERATE` | — → `204` |
| POST | `/posts/{postId}/media` | `POST_UPDATE_OWN` | multipart `file` (ảnh hoặc pdf/office/txt/csv/zip ≤ 10 MB, ≤ 10 tệp/bài) → `201` |
| DELETE | `/posts/{postId}/media/{mediaId}` | `POST_UPDATE_OWN` | — → `204` |
| GET | `/posts/{postId}/media/{mediaId}/url` | `POST_READ` | — → `{url, expiresAt, ...}` signed URL 10 phút |
| PUT / DELETE | `/posts/{postId}/pin` | `POST_MODERATE` | — (tối đa 5 bài ghim/tenant) |
| PUT / DELETE | `/posts/{postId}/hide` | `POST_MODERATE` | PUT `{reason}` ẩn bài; DELETE bỏ ẩn |
| GET | `/posts/{postId}/comments` | `POST_READ` | `after`, `limit` (1..100) → `{items, nextAfter}` |
| POST | `/posts/{postId}/comments` | `CONTENT_INTERACT` | `{content}` (≤ 2000) → `201` |
| PUT / DELETE | `/posts/{postId}/comments/{commentId}` | `CONTENT_INTERACT` / `POST_MODERATE` | PUT `{content}` chỉ người viết; DELETE → `204` |
| GET | `/posts/{postId}/reactions` | `POST_READ` | `type?`, `before`, `limit` → `{items, nextBefore}` |
| PUT / DELETE | `/posts/{postId}/reactions` | `CONTENT_INTERACT` | PUT `{type: LIKE\|LOVE\|HAHA\|WOW\|SAD\|ANGRY}` → `{total, byType, myReaction}` |
| GET | `/tags` | `POST_READ` / `BLOG_READ` | `q`, `limit` (1..20) |

**Blogs** — base path `/api/blogs/tenants/{tenantId}`

| Method | Endpoint | Permission | Body / tham số |
|---|---|---|---|
| GET | `/blogs` | `BLOG_READ` | `before`, `limit` (1..50), `categoryId`, `tag`, `q` (full-text) → `{items, nextBefore}` |
| GET | `/blogs/mine` | `BLOG_CREATE` | `status?`, `before`, `limit` |
| GET | `/blogs/review-queue` | `BLOG_REVIEW` | `after`, `limit` (1..100) |
| GET | `/blogs/{blogId}` · `/blogs/by-slug/{slug}` | `BLOG_READ` | — |
| POST | `/blogs` | `BLOG_CREATE` | `{title, summary?, body (JSON ProseMirror type=doc), categoryId?, coverMediaId?, visibility? (COMPANY mặc định \| PUBLIC), tags?}` → `201` (`DRAFT`) |
| PUT | `/blogs/{blogId}` | `BLOG_UPDATE_OWN` | như trên — chỉ tác giả; bài đã xuất bản cần thêm `BLOG_PUBLISH` |
| DELETE | `/blogs/{blogId}` | `BLOG_DELETE_OWN` / `BLOG_MANAGE` | — → `204` |
| POST | `/blogs/{blogId}/submit` · `/withdraw` | `BLOG_UPDATE_OWN` | — |
| POST | `/blogs/{blogId}/publish` | `BLOG_PUBLISH` | — (bài của chính mình, bỏ qua duyệt) |
| POST | `/blogs/{blogId}/approve` · `/reject` | `BLOG_REVIEW` | approve `{comment?}`; reject `{reason}` — không tự duyệt bài mình |
| POST | `/blogs/{blogId}/archive` | `BLOG_UPDATE_OWN` / `BLOG_MANAGE` | — |
| GET | `/blogs/{blogId}/revisions` · `/reviews` | `BLOG_READ` | tác giả / người duyệt / quản lý |
| POST | `/blogs/{blogId}/media` | `BLOG_UPDATE_OWN` | multipart `file` (ảnh ≤ 10 MB, ≤ 30 ảnh/blog) → `201` |
| GET | `/blogs/{blogId}/media/{mediaId}/url` | `BLOG_READ` | — |
| … | `/blogs/{blogId}/comments`, `/reactions` | như post (gỡ bình luận người khác cần `BLOG_MANAGE`) | như post |
| GET | `/categories` | `BLOG_READ` | `q?` (không dấu, khớp chuỗi con trong tên; rỗng → cả danh sách) |
| POST / PUT | `/categories[/{categoryId}]` | `BLOG_MANAGE` | `{name, sortOrder?, active?}` |

**Blog công khai** — base path `/api/public/blogs/tenants/{tenantId}`, **không cần JWT**, chỉ đọc bài `PUBLIC` đã
xuất bản (bài lưu trữ vẫn mở được bằng id/slug). Bài nội bộ, bản nháp, id/slug không có → `404`.

| Method | Endpoint | Permission | Body / tham số |
|---|---|---|---|
| GET | `/blogs` | — | `before` (phải là bài công khai, không thì `400`), `limit` (1..50), `categoryId`, `tag`, `q` → `{items, nextBefore}` |
| GET | `/blogs/{blogId}` · `/blogs/by-slug/{slug}` | — | → `BlogView` (`lastReview` luôn `null`, tăng lượt xem) |
| GET | `/blogs/{blogId}/media/{mediaId}/url` | — | → `{url, expiresAt, ...}` signed URL 10 phút |

## Roster và đổi ca vòng
Chi tiết DTO và quy tắc ở [Roster](../src/main/java/vn/crewlink/roster/README.md) và
[Graph](../src/main/java/vn/crewlink/graph/README.md). Base path `/api/roster/tenants/{tenantId}`.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST/GET | `/skills`, `/lines` | ROSTER_CONFIGURE / ROSTER_READ | kỹ năng, dây chuyền và yêu cầu cấp tối thiểu |
| PUT | `/employees/{employeeId}/skills` | ROSTER_CONFIGURE | thay cả tập cấp kỹ năng |
| POST/GET | `/slots`, `/slots?from&to` | ROSTER_CONFIGURE / ROSTER_READ | tối đa 63 ngày |
| PUT | `/slots/{slotId}/members` | ROSTER_CONFIGURE | thay cả tập thành viên |
| PUT | `/slots/{slotId}/min-members` | ROSTER_CONFIGURE | đặt số người tối thiểu của ô ca (0–100) |
| POST/DELETE | `/swap-wants`, `/swap-wants/{id}` | ROSTER_SWAP | nguyện vọng nhận ca |
| POST | `/swap-cycles/proposals` | ROSTER_SWAP | tạo đề xuất 2–4 người, `expiryHours` 1–168 (mặc định 24); graph xác minh trước khi lưu; 409 nếu không hợp lệ, 503 nếu Neo4j lỗi |
| GET | `/swap-cycles/proposals`, `/swap-cycles/proposals/{id}` | ROSTER_READ | danh sách toàn công ty (quản lý); `?employeeId=` chỉ lấy đề xuất người đó tham gia (chính nhân viên hoặc quản lý) |
| POST | `/swap-cycles/proposals/{id}/responses` | ROSTER_SWAP | `{employeeId, decision: ACCEPT\|REJECT, reason?}`; tất cả đồng ý thì đổi thành viên các ô ca |
| POST | `/swap-cycles/proposals/{id}/cancel?employeeId=` | ROSTER_SWAP | chỉ người đề xuất |

Trạng thái đề xuất: `PROPOSED`, `ACCEPTED`, `REJECTED`, `EXPIRED`, `CANCELLED`. Hết hạn được cập nhật khi đề xuất được đọc, phản hồi hoặc huỷ.
Graph: `/api/graph/tenants/{t}/roster/slots/{slotId}/replacements`, `/roster/swap-cycles`, `/roster/skill-risks`, `/roster/cross-training`, `/roster/shortages?from&to`, `/policies/coverage?type&date=`, `/org/succession?date&leaveWithinDays=`, `/org/units/{unitId}/simulate-move?newParentId&date=`; `GET /api/graph/sync-latency`, `POST /api/graph/reconcile?tenantId=`.

## Health và tài liệu liên quan

```http
GET /actuator/health
```

Endpoint health dùng để kiểm tra backend đang chạy. Chi tiết invariant và DTO
theo module nằm ở các README: [IAM](../src/main/java/vn/crewlink/iam/README.md),
[Employee](../src/main/java/vn/crewlink/employee/README.md),
[Organization](../src/main/java/vn/crewlink/organization/README.md),
[Storage](../src/main/java/vn/crewlink/storage/README.md),
[Workflow](../src/main/java/vn/crewlink/workflow/README.md),
[Chat](../src/main/java/vn/crewlink/chat/README.md).

Chấm công bất thường: `GET /api/attendance/tenants/{t}/punches/anomalies?from&to&jumpMinutes=` (`ATTENDANCE_AUDIT`) trả `SAME_COORDINATES` và `SITE_JUMP`, không kèm tọa độ.

Điều động gợi ý: `GET/PUT /api/roster/tenants/{t}/positions/{positionId}/requirements` (đọc `ROSTER_READ`, ghi `ROSTER_CONFIGURE`; PUT nhận `{minLevels: {skillId: 1..5}}`, thay toàn bộ), `GET /api/roster/tenants/{t}/employees/{id}/skills`, `GET /api/graph/tenants/{t}/org/positions/{positionId}/candidates?date&leaveWithinDays=14&limit=10` (`GRAPH_SCOPE_QUERY` và `ROSTER_READ`).

Hồ sơ công ty: `/api/documents/tenants/{t}/groups[/defaults]`, `/documents[/{id}]`, `/documents/{id}/files`, `/activate`, `/supersede`, `/files/{fileId}/url` (`DOCUMENT_READ`, `DOCUMENT_MANAGE`); xem `src/main/java/vn/crewlink/document/README.md`.
