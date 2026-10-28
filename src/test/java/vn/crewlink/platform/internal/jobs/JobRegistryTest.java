package vn.crewlink.platform.internal.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Danh mục job phải liệt kê được job @Scheduled thật, kể cả khi Spring bọc runnable của task. */
class JobRegistryTest {

	static class Sample {
		@Scheduled(cron = "0 0 3 * * *")
		void nightly() {}

		@Scheduled(fixedDelay = 5000)
		void often() {}
	}

	@Configuration
	@EnableScheduling
	static class Config {
		@Bean Sample sample() { return new Sample(); }
		@Bean JobRegistry registry(org.springframework.beans.factory.ObjectProvider<org.springframework.scheduling.config.ScheduledTaskHolder> holders) { return new JobRegistry(holders); }
	}

	@Test
	void listsScheduledMethods() {
		try (var context = new AnnotationConfigApplicationContext(Config.class)) {
			List<JobRegistry.Job> jobs = context.getBean(JobRegistry.class).jobs();
			assertThat(jobs).extracting(JobRegistry.Job::key).containsExactly("Sample.nightly", "Sample.often");
			assertThat(jobs).extracting(JobRegistry.Job::type).containsExactly("CRON", "FIXED_DELAY");
		}
	}
}
