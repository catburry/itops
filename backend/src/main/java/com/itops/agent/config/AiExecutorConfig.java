package com.itops.agent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * AI 调用专用线程池：与 Tomcat 请求线程隔离。
 * AI 属于慢依赖（本地模型可达数十秒），若直接在请求线程里等待，会拖垮整个 Web 容器；
 * 这里用有界队列 + 拒绝策略，过载时快速降级而不是无限堆积。
 */
@Configuration
public class AiExecutorConfig {

    @Bean(name = "aiTaskExecutor")
    public ThreadPoolTaskExecutor aiTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(16);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("ai-call-");
        // 队列满时直接拒绝，由调用方转成降级结果，避免请求无限排队
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.initialize();
        return executor;
    }
}
