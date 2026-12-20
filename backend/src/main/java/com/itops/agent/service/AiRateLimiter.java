package com.itops.agent.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 基于 Redis 有序集合的滑动窗口限流，按用户维度限制 AI 对话调用频率。
 * <p>
 * AI 推理开销大，按人限流可以挡住误触和恶意刷接口；Redis 不可用时放行（fail-open），
 * 避免限流组件本身成为新的单点。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiRateLimiter {

    private static final String KEY_PREFIX = "itops:rate:ai:";
    private static final long WINDOW_MS = 60_000L;

    /**
     * 原子执行：清理窗口外的旧记录 -> 统计窗口内请求数 -> 未超限则记录当前请求。
     * 返回 1 表示放行，0 表示触发限流。
     */
    private static final DefaultRedisScript<Long> SLIDING_WINDOW = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]
            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            if redis.call('ZCARD', key) >= limit then
                return 0
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    @Value("${ai.rate-limit.per-minute:10}")
    private int perMinute;

    /**
     * 尝试获取一次调用额度。
     *
     * @return true 放行，false 触发限流
     */
    public boolean tryAcquire(Long userId) {
        String key = KEY_PREFIX + userId;
        long now = System.currentTimeMillis();
        String member = now + "-" + userId + "-" + System.nanoTime();
        try {
            Long allowed = redisTemplate.execute(SLIDING_WINDOW, List.of(key),
                    String.valueOf(now), String.valueOf(WINDOW_MS), String.valueOf(perMinute), member);
            return allowed != null && allowed == 1L;
        } catch (Exception ex) {
            log.warn("AI 限流依赖 Redis 不可用，本次请求放行：{}", ex.getMessage());
            return true;
        }
    }
}
