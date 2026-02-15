package com.tgmeng.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class ThreadPoolConfig {

    @Value("${my-config.runtime-guard.executor.cpu-core-multiple:1}")
    private int cpuCoreMultiple;

    @Value("${my-config.runtime-guard.executor.max-core-multiple:2}")
    private int maxCoreMultiple;

    @Value("${my-config.runtime-guard.executor.queue-capacity:200}")
    private int queueCapacity;

    @Bean
    public ThreadPoolTaskExecutor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

        int cpuCount = Runtime.getRuntime().availableProcessors();
        int corePoolSize = Math.max(2, cpuCount * cpuCoreMultiple);
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(Math.max(corePoolSize, corePoolSize * maxCoreMultiple));

        // 减小排队长度，避免内存持续堆积（以内存换时间）
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("taskExecutor-");

        // 队列满后由调用方线程执行，形成自然限流
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());

        executor.initialize();
        return executor;
    }
}
