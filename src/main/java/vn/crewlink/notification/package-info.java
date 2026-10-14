/**
 * Thông báo IN_APP, mail và push.
 * Producer chỉ gọi {@link vn.crewlink.platform.NotificationService}.
 */
@org.springframework.modulith.ApplicationModule(allowedDependencies = "platform")
@vn.crewlink.platform.RequiredModules({"platform"})
package vn.crewlink.notification;
