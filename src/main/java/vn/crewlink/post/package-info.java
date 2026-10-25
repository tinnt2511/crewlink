/**
 * Nội dung nội bộ theo công ty: Posts (bài ngắn trên bảng tin, đăng ngay, moderator ẩn/ghim) và Blogs (bài dài
 * rich-text, có quy trình duyệt trước khi xuất bản), dùng chung tag, bình luận một cấp và cảm xúc.
 * Tra tên/avatar tác giả qua {@link vn.crewlink.iam.UserDirectory}; tệp lưu qua
 * {@link vn.crewlink.storage.StorageService#storeForRecord} với policy riêng; phạm vi GROUP dựa trên đơn vị tổ chức
 * hiện tại của nhân viên ({@link vn.crewlink.employee.EmployeeQuery}, {@link vn.crewlink.organization.OrganizationQuery}).
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"platform", "iam", "storage", "audit", "employee", "organization"})
@vn.crewlink.platform.RequiredModules({"platform", "organization", "employee", "iam", "storage", "audit"})
package vn.crewlink.post;
