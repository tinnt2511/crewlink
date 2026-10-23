/**
 * Hồ sơ công ty (pháp lý, ủy quyền, biểu mẫu...): nhóm hồ sơ theo từng công ty, tài liệu có phiên bản tệp, vòng đời
 * hiệu lực → hết hạn → lưu trữ và nhắc hạn. Tệp lưu qua {@link vn.crewlink.storage.StorageService#storeForRecord}
 * với policy riêng của module này; thông báo đi qua {@link vn.crewlink.platform.NotificationService}.
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"platform", "iam", "storage", "audit"})
@vn.crewlink.platform.RequiredModules({"platform", "iam", "storage", "notification"})
package vn.crewlink.document;
