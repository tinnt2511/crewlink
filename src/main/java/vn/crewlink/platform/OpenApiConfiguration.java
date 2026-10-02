package vn.crewlink.platform;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

/**
 * Cấu hình metadata dùng chung cho Swagger UI; scheme bearer giúp người dùng
 * thử các endpoint được bảo vệ mà không phải tự sửa từng operation.
 */
@Configuration
@OpenAPIDefinition(
		info = @Info(
				title = "CrewLink API",
				version = "v1",
				description = "REST API quản trị nhân sự và quy trình vận hành CrewLink"
		),
		security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
		name = "bearerAuth",
		type = SecuritySchemeType.HTTP,
		scheme = "bearer",
		bearerFormat = "JWT"
)
public class OpenApiConfiguration {
}
