package vn.crewlink.platform.internal.trace;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ghi {@link ApiRequestTrace} xuống DB bất đồng bộ.
 *
 * <p>Ghi đồng bộ sẽ cộng thêm một round-trip DB vào latency của MỌI request,
 * nên đẩy sang virtual thread. Số bản ghi đang chờ bị chặn trần bởi
 * {@link Semaphore}: khi DB chậm/sập, trace bị bỏ (kèm cảnh báo) thay vì dồn
 * vô hạn task vào bộ nhớ — nhật ký truy vết không được phép làm sập API chính.
 * Dòng access log vẫn luôn có trong log ứng dụng nên không mất dấu hoàn toàn.
 */
@Component
class ApiTraceRecorder implements DisposableBean {

	private static final Logger log = LoggerFactory.getLogger(ApiTraceRecorder.class);

	private final ApiRequestLogRepository repository;
	private final boolean persistEnabled;
	private final Semaphore permits;
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	ApiTraceRecorder(ApiRequestLogRepository repository,
			@Value("${crewlink.trace.persist:true}") boolean persistEnabled,
			@Value("${crewlink.trace.max-pending:1000}") int maxPending) {
		this.repository = repository;
		this.persistEnabled = persistEnabled;
		this.permits = new Semaphore(Math.max(1, maxPending));
	}

	void record(ApiRequestTrace trace) {
		if (!persistEnabled) {
			return;
		}
		if (!permits.tryAcquire()) {
			log.warn("Bỏ qua lưu trace {} vì hàng đợi ghi đang đầy", trace.traceId());
			return;
		}
		try {
			executor.execute(() -> {
				try {
					repository.save(new ApiRequestLog(trace));
				}
				catch (RuntimeException ex) {
					log.warn("Không lưu được trace {}: {}", trace.traceId(), ex.getMessage());
				}
				finally {
					permits.release();
				}
			});
		}
		catch (RejectedExecutionException ex) {
			// Đang shutdown context — không còn ghi được, bỏ qua.
			permits.release();
		}
	}

	@Override
	public void destroy() throws InterruptedException {
		// Cho các bản ghi đang chờ cơ hội flush trước khi DataSource bị đóng.
		executor.shutdown();
		if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
			executor.shutdownNow();
		}
	}
}
