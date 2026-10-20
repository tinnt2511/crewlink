package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import vn.crewlink.graph.GraphUnavailableException;

class ScopeServiceTest {
	private final UUID tenant = UUID.randomUUID(), manager = UUID.randomUUID();
	private final LocalDate day = LocalDate.of(2026, 10, 20);

	@Test void redisFailureDegradesToNeo4jAndNeo4jFailureIsNotSwallowed() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("redis down"));
		Neo4jReader neo4j = mock(Neo4jReader.class);
		when(neo4j.read(anyString(), anyMap())).thenReturn(List.of());
		var service = new ScopeService(neo4j, new ScopeCache(redis, Duration.ofSeconds(10)));
		assertThat(service.employeesManagedBy(tenant, manager, day, day)).isEmpty(); // Redis hỏng không làm hỏng truy vấn
		new ScopeCache(redis, Duration.ofSeconds(10)).invalidate(tenant);               // vô hiệu hóa lỗi chỉ cảnh báo

		when(neo4j.read(anyString(), anyMap())).thenThrow(new GraphUnavailableException("down", null));
		assertThatThrownBy(() -> service.employeesManagedBy(tenant, manager, day, day)).isInstanceOf(GraphUnavailableException.class);
	}

	@Test void rejectsInvalidRangesBeforeTouchingAnyStore() {
		Neo4jReader neo4j = mock(Neo4jReader.class);
		var service = new ScopeService(neo4j, mock(ScopeCache.class));
		assertThatThrownBy(() -> service.employeesManagedBy(tenant, manager, day, day.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.employeesManagedBy(tenant, manager, day, day.plusDays(400))).isInstanceOf(IllegalArgumentException.class);
		verify(neo4j, never()).read(any(), any());
	}
}
