# Salary — lịch sử lương và phụ cấp

Module lưu các phiên bản lương theo effective dating. Mỗi nhân viên trong một
tenant chỉ có một bản ghi đang mở; khi thêm bản ghi mới, bản ghi cũ được đóng
trước khi insert bản ghi mới. PostgreSQL exclusion constraint là lớp bảo vệ
cuối cùng chống khoảng hiệu lực chồng lấn.

`GET /api/salary/tenants/{tenantId}/employees/{employeeId}/history` yêu cầu
`SALARY_READ`; `POST` cùng path yêu cầu `SALARY_WRITE`. Dữ liệu thay đổi được
ghi vào audit dưới aggregate type `SALARY_RECORD`, không ghi giá trị nhạy cảm
vào log.

## Phạm vi dữ liệu (issue #85)

`GET /current` lọc theo nhân viên được xem hôm nay; `GET /employees/{id}/history` chặn nhân viên ngoài phạm vi (COMPANY, SELF hoặc cây tổ chức quản lý, tính theo ngày hôm nay). Ghi lương vẫn yêu cầu COMPANY. Neo4j lỗi → 503. Xem README `iam`.
