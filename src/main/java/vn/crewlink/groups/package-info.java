/**
 * Nhóm nhân sự (phòng ban, dự án, sở thích): thành viên, vai trò trong nhóm và yêu cầu tham gia.
 * Module khác chỉ đọc vai trò qua {@link vn.crewlink.groups.GroupMembershipQuery} và lắng nghe
 * {@link vn.crewlink.groups.GroupMembershipChanged} / {@link vn.crewlink.groups.GroupDeleted},
 * không bao giờ chạm vào {@code groups.internal}.
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"platform", "iam", "employee", "audit"})
@vn.crewlink.platform.RequiredModules({"platform", "iam", "employee", "audit", "notification"})
package vn.crewlink.groups;
