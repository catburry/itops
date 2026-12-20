package com.itops.agent.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * 限流器的两条关键路径：正常限流与 Redis 故障时放行。
 */
@ExtendWith(MockitoExtension.class)
class AiRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @InjectMocks
    private AiRateLimiter rateLimiter;

    @Test
    void rejectsRequestWhenWindowIsFull() {
        doReturn(0L).when(redisTemplate).execute(any(), anyList(), any(), any(), any(), any());

        assertFalse(rateLimiter.tryAcquire(1L));
    }

    @Test
    void failsOpenWhenRedisIsDown() {
        doThrow(new RuntimeException("connection refused"))
                .when(redisTemplate).execute(any(), anyList(), any(), any(), any(), any());

        assertTrue(rateLimiter.tryAcquire(1L));
    }
}
