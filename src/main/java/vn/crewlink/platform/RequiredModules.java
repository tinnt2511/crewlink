package vn.crewlink.platform;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Khai báo các module bắt buộc phải có (Dependencies) để module hiện tại có thể hoạt động.
 * <p>
 * Nếu thiếu bất kỳ module phụ thuộc nào trong danh sách, hệ thống sẽ dừng khởi động
 * và ném {@link ModuleDependencyException} với thông báo lỗi chi tiết.
 */
@Documented
@Target({ElementType.TYPE, ElementType.PACKAGE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiredModules {

	/** Danh sách tên module bắt buộc (vd: {"organization", "iam"}). */
	String[] value();
}
