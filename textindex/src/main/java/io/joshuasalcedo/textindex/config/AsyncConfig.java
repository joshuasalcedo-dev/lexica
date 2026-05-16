package io.joshuasalcedo.textindex.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Dedicated thread pool for projection work.
 * <p>
 * Sizing: projection is mixed CPU (compression, language detection) and IO (Elasticsearch).
 * Default to {@code Runtime.availableProcessors() * 2}, override via properties.
 * <p>
 * Rejection policy is {@link ThreadPoolExecutor.CallerRunsPolicy}: under sustained
 * overload the publishing thread executes the task itself, providing natural
 * back-pressure rather than dropping events silently.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

	@Bean(name = "projectionExecutor")
	public Executor projectionExecutor(
			@Value("${textindex.projection.core-pool-size:#{T(java.lang.Runtime).getRuntime().availableProcessors() * 2}}") int corePoolSize,
			@Value("${textindex.projection.max-pool-size:#{T(java.lang.Runtime).getRuntime().availableProcessors() * 4}}") int maxPoolSize,
			@Value("${textindex.projection.queue-capacity:500}") int queueCapacity) {
		var executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(corePoolSize);
		executor.setMaxPoolSize(maxPoolSize);
		executor.setQueueCapacity(queueCapacity);
		executor.setThreadNamePrefix("text-projection-");
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(30);
		executor.initialize();
		return executor;
	}
}
