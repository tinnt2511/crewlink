package vn.crewlink.platform.internal.jobs;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import io.micrometer.observation.ObservationRegistry;

/**
 * Gắn bộ ghi lịch sử vào bộ lập lịch. Dùng registry riêng thay vì registry của Spring Boot để không phụ thuộc cấu hình
 * actuator và không kéo thêm metric/tracing của các handler khác vào job.
 */
@Configuration(proxyBeanMethods = false)
class JobObservationConfig implements SchedulingConfigurer {

	private final JobRunRecorder recorder;

	JobObservationConfig(JobRunRecorder recorder) { this.recorder = recorder; }

	@Override
	public void configureTasks(ScheduledTaskRegistrar registrar) {
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);
		registrar.setObservationRegistry(registry);
	}
}
