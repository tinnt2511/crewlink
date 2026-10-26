# Prompt: sửa các test đỏ trên main (repo SiteForceOS/crewlink)

Bạn làm việc trong repo `SiteForceOS/crewlink` (Spring Boot 4, Java 25, Spring Modulith, Postgres + Neo4j qua Testcontainers). Đọc `AGENTS.md` trước; tuân thủ ranh giới module, không sửa migration đã có, và chạy `ModularityTests` nếu chạm cấu trúc package/import chéo module.

## Mục tiêu
Làm `./mvnw clean verify` xanh hoàn toàn trên nhánh từ `main`. Sửa **nguyên nhân gốc**; không skip, `@Disabled` hay nới lỏng assertion để qua test. Nếu lỗi nằm ở code production thì sửa code production, nếu lỗi nằm ở dữ liệu/giả định của test thì sửa test.

## Môi trường
- Cần Docker (Testcontainers) và JDK 25. Trong container cloud: chạy `dockerd &` rồi cài Temurin 25 (vd. tải từ api.adoptium.net), đặt `JAVA_HOME`.
- Chạy nhanh từng lớp: `./mvnw -q test -Dtest=TênLớp`. Báo cáo ở `target/surefire-reports/*.txt`.
- Chạy cả suite khi xong (~vài phút) để chắc không có lỗi phụ thuộc thứ tự.

## Danh sách test đỏ đã quan sát (cả suite: 388 test, 4 lớp đỏ)
1. `vn.crewlink.graph.DeviceGraphIntegrationTest.reconcileRestoresMissingPunchesAndDropsVoidedOnes`
   - `insertPunch` (dòng ~179) chèn punch nguồn `GPS` không có tọa độ, vi phạm check `ck_attendance_gps_coordinates`. Nhiều khả năng sửa ở test (truyền lat/lng hợp lệ hoặc đổi nguồn), kiểm tra constraint trong migration attendance để chắc ý đồ.
2. `vn.crewlink.platform.JobHistoryIntegrationTest.listsRegisteredJobsAndRecordsARealRun`
   - Mong >= 9 job đăng ký nhưng thấy 0 (dòng ~64). Tìm xem registry job được nạp ở đâu, vì sao rỗng trong test (thứ tự/ngữ cảnh Spring, thiếu bean, hay job mới thêm chưa đăng ký).
3. `vn.crewlink.platform.UpgradeIntegrationTest` (3 test lỗi: `rejectsTakingOwnershipOfAnotherModulesPermission`, `rollsBackPermissionWritesIfSettingsFail`, `standaloneUpgradeDiscoversModulesAndPreservesIdsAndOverridesOnRerun`)
   - `IllegalArgumentException: Permission belongs to another module: LEAVE_READ` từ `iam.PermissionUpgradeService.upgrade` (dòng ~62). Điều tra: quyền `LEAVE_READ` thuộc module nào, test/fixture hay seed đang gán sai module, hay logic phát hiện module sai.
4. `vn.crewlink.workflow.internal.OrgTreeGraphFailureIntegrationTest.fallsBackToFixedApproversAndNotifiesRequester`
   và `vn.crewlink.workflow.internal.OrgTreeWorkflowIntegrationTest` (`leaveGoesThroughEveryLevelOfTheOrgTreeInOrder`, `managerOnLeaveHandsOffToDelegateAndHistoryNamesBoth`)
   - Assertion trên instance `LEAVE_REQUEST` thất bại: `currentApproverUserId=null`, `canDecide=false`, `currentStep=1` dù `approverSource` là `ORG_TREE`/`FIXED_FALLBACK`. Đọc đầy đủ message trong `target/surefire-reports` để biết trường nào lệch. Nghi ngờ liên quan đến việc giải quyết người duyệt theo cây tổ chức qua Neo4j (đồng bộ bất đồng bộ qua event, hoặc quyền/đồ thị chưa sẵn sàng lúc assert).

## Lưu ý
- Ba test sau **đã xanh** khi chạy riêng, không cần sửa trừ khi chúng đỏ lại trong lần chạy cả suite của bạn: `AttendanceIntegrationTest.webPunchSkipsGeofenceAndRecordsActor`, `ManualPunchIntegrationTest`, `TimesheetReviewIntegrationTest`. `ManualPunchIntegrationTest` từng mất ~71s ở lần chạy đầu, có thể flaky theo tải.
- Mỗi lớp lỗi có thể do commit khác nhau: dùng `git log`/`git blame` trên test và code liên quan để xác định thay đổi gây hồng.
- Commit nhỏ, thông điệp tiếng Việt theo convention của repo; push lên nhánh được giao, không tạo PR trừ khi được yêu cầu.

## Báo cáo cuối
Với mỗi test: nguyên nhân gốc, cách sửa, và kết quả `./mvnw clean verify` (số test chạy/đỏ). Nói rõ nếu có test không sửa được và lý do.
