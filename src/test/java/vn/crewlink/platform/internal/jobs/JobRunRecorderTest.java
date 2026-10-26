package vn.crewlink.platform.internal.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;
import org.springframework.test.util.ReflectionTestUtils;

class JobRunRecorderTest {
	static class SampleJob { public void nightly() {} }

	private final ScheduledJobRunRepository runs = mock(ScheduledJobRunRepository.class);
	private final JobRegistry registry = mock(JobRegistry.class);
	private final JobRunRecorder recorder = new JobRunRecorder(runs, registry);
	private final String key = "SampleJob.nightly";
	private ScheduledJobRun stored;

	@BeforeEach void wire() {
		when(runs.save(any(ScheduledJobRun.class))).thenAnswer(inv -> {
			ScheduledJobRun row = inv.getArgument(0);
			if (row.getId() == null) ReflectionTestUtils.setField(row, "id", UUID.randomUUID());
			stored = row;
			return row;
		});
		when(runs.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(stored));
	}

	private ScheduledTaskObservationContext context() throws Exception {
		Method method = SampleJob.class.getMethod("nightly");
		return new ScheduledTaskObservationContext(new SampleJob(), method);
	}

	@Test void recordsSuccessfulRunWithDuration() throws Exception {
		when(registry.persistEveryRun(key)).thenReturn(true);
		var ctx = context();
		recorder.onStart(ctx);
		assertThat(stored.getStatus()).isEqualTo("RUNNING");
		assertThat(recorder.stats(key).running()).isTrue();
		ctx.setComplete(true);
		recorder.onStop(ctx);
		assertThat(stored.getStatus()).isEqualTo("SUCCESS");
		assertThat(stored.getDurationMs()).isNotNull().isGreaterThanOrEqualTo(0);
		assertThat(stored.getJobKey()).isEqualTo(key);
		var stats = recorder.stats(key);
		assertThat(stats.runs()).isEqualTo(1);
		assertThat(stats.failures()).isZero();
		assertThat(stats.running()).isFalse();
	}

	@Test void recordsFailureWithErrorMessage() throws Exception {
		when(registry.persistEveryRun(key)).thenReturn(true);
		var ctx = context();
		recorder.onStart(ctx);
		ctx.setError(new IllegalStateException("Neo4j hỏng"));
		recorder.onStop(ctx);
		assertThat(stored.getStatus()).isEqualTo("FAILED");
		assertThat(stored.getErrorMessage()).isEqualTo("IllegalStateException: Neo4j hỏng");
		assertThat(recorder.stats(key).failures()).isEqualTo(1);
		assertThat(recorder.stats(key).lastError()).contains("Neo4j hỏng");
	}

	@Test void incompleteRunWithoutErrorIsFailure() throws Exception {
		when(registry.persistEveryRun(key)).thenReturn(true);
		var ctx = context();
		recorder.onStart(ctx);
		recorder.onStop(ctx);
		assertThat(stored.getStatus()).isEqualTo("FAILED");
	}

	@Test void frequentJobDoesNotPersistSuccessButPersistsFailure() throws Exception {
		when(registry.persistEveryRun(key)).thenReturn(false);
		var ok = context();
		recorder.onStart(ok);
		ok.setComplete(true);
		recorder.onStop(ok);
		verify(runs, never()).save(any());
		assertThat(recorder.stats(key).runs()).isEqualTo(1);

		var bad = context();
		recorder.onStart(bad);
		bad.setError(new RuntimeException("lỗi"));
		recorder.onStop(bad);
		ArgumentCaptor<ScheduledJobRun> saved = ArgumentCaptor.forClass(ScheduledJobRun.class);
		verify(runs, times(1)).save(saved.capture());
		assertThat(saved.getValue().getStatus()).isEqualTo("FAILED");
		assertThat(recorder.stats(key).runs()).isEqualTo(2);
		assertThat(recorder.stats(key).failures()).isEqualTo(1);
	}

	@Test void databaseFailureNeverBreaksTheJob() throws Exception {
		when(registry.persistEveryRun(key)).thenReturn(true);
		when(runs.save(any(ScheduledJobRun.class))).thenThrow(new IllegalStateException("db down"));
		var ctx = context();
		recorder.onStart(ctx);
		ctx.setComplete(true);
		recorder.onStop(ctx);
		assertThat(recorder.stats(key).runs()).isEqualTo(1);
	}
}
