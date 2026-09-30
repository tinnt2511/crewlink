/**
 * Hồ sơ nhân sự, Vị trí &amp; Chức danh, Quá trình công tác.
 * <p>
 * API công khai của module này là {@link vn.crewlink.employee.EmployeeAssignmentChanged}
 * — event phát ra mỗi khi một điều động (assignment) mới có hiệu lực, để các
 * module khác (graph, IAM, chấm công, lương...) phản ứng mà không cần gọi
 * thẳng vào employee.internal.
 */
@vn.crewlink.platform.RequiredModules({"organization"})
package vn.crewlink.employee;
