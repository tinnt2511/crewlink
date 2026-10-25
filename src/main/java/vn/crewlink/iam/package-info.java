/**
 * Xác thực JWT, phân quyền RBAC và khai báo PermissionPatch.
 * Dùng API nền tảng từ platform; tác vụ permissions tham gia upgrade qua UpgradeTask.
 * {@link vn.crewlink.iam.DataScopeService} thực thi scope COMPANY/SELF/ORG_UNIT cho module chấm công, nghỉ phép, lương.
 */
package vn.crewlink.iam;
