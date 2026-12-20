package com.itops.agent.service;

import com.itops.agent.dto.AiChatDTO;
import com.itops.agent.entity.SysUser;
import com.itops.agent.mapper.AiChatLogMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.AiChatResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * AI 线程池过载时的降级行为：不阻塞调用方，直接返回可读的降级结果。
 */
@ExtendWith(MockitoExtension.class)
class AiServiceAsyncTest {

    @Mock
    private RestClient aiRestClient;
    @Mock
    private AiCircuitBreaker circuitBreaker;
    @Mock
    private AiChatLogMapper chatLogMapper;
    @Mock
    private CurrentUser currentUser;
    @Mock
    private ThreadPoolTaskExecutor aiTaskExecutor;

    @Test
    void returnsDegradedResultWhenPoolRejects() {
        doThrow(new RejectedExecutionException("queue full"))
                .when(aiTaskExecutor).execute(any(Runnable.class));

        AiService aiService = new AiService(aiRestClient, circuitBreaker,
                chatLogMapper, currentUser, aiTaskExecutor);

        SysUser me = new SysUser();
        me.setId(1L);
        me.setUsername("employee");
        me.setRole("EMPLOYEE");

        AiChatDTO dto = new AiChatDTO();
        dto.setMessage("网络断了怎么办");

        AiChatResult result = aiService.chatAsync("Bearer token", dto, me).join();

        assertTrue(Boolean.TRUE.equals(result.getDegraded()));
        assertTrue(result.getReply().contains("繁忙"));
    }
}
