/**
 * Chat 1-1 giữa hai tài khoản: REST cho lịch sử/danh sách, WebSocket STOMP cho realtime.
 * Tra hồ sơ người dùng qua {@link vn.crewlink.iam.UserDirectory}; push tin mới đi qua
 * {@link vn.crewlink.platform.NotificationService} (template CHAT_MESSAGE), không dùng Firebase trực tiếp.
 * Ảnh/tệp lưu qua {@link vn.crewlink.storage.StorageService#storeForRecord} với policy riêng của chat.
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"platform", "iam", "storage"})
@vn.crewlink.platform.RequiredModules({"platform", "iam", "storage", "notification"})
package vn.crewlink.chat;
