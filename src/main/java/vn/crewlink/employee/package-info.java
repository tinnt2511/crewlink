/**
 * Hồ sơ nhân sự, Vị trí &amp; Chức danh, Quá trình công tác.
 * <p>
 * {@link vn.crewlink.employee.EmployeeAssignmentChanged} báo điều động đã đổi;
 * {@link vn.crewlink.employee.EmployeeQuery} chỉ trả snapshot phi nhạy cảm
 * cho hợp đồng, chấm công và phép. Module khác không gọi employee.internal.
 */
@vn.crewlink.platform.RequiredModules({"organization"})
package vn.crewlink.employee;
