/**
 * Lịch họp và lịch hoạt động: sự kiện của nhóm (cả nhóm hoặc chỉ người được mời) và sự kiện toàn công ty.
 * Lặp lại theo RRULE rút gọn, trả lời tham dự theo từng buổi, nhắc lịch qua NotificationService và điểm danh.
 * Quyền trong nhóm đọc qua {@link vn.crewlink.groups.GroupMembershipQuery}; phản ứng với nhóm bị xoá hoặc
 * thành viên rời nhóm qua domain event của module groups.
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"platform", "iam", "employee", "groups", "organization", "audit"})
@vn.crewlink.platform.RequiredModules({"platform", "iam", "employee", "groups", "organization", "audit", "notification"})
package vn.crewlink.events;
