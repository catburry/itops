package com.itops.agent.controller;

import com.itops.agent.common.ApiResult;
import com.itops.agent.common.BusinessException;
import com.itops.agent.dto.AiChatDTO;
import com.itops.agent.entity.SysUser;
import com.itops.agent.service.AiRateLimiter;
import com.itops.agent.service.AiService;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.AiChatResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * AI 助手接口：前端只访问 Java，由 Java 代理 Python 并透传 Sa-Token。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiChatController {

    private final AiService aiService;
    private final AiRateLimiter aiRateLimiter;
    private final CurrentUser currentUser;

    @PostMapping("/chat")
    public CompletableFuture<ApiResult<AiChatResult>> chat(
            @Valid @RequestBody AiChatDTO dto,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        // 登录态与限流都在请求线程内完成，异步线程里不再访问 ThreadLocal
        SysUser me = currentUser.get();
        if (!aiRateLimiter.tryAcquire(me.getId())) {
            throw new BusinessException(429, "AI 调用过于频繁，请稍后再试");
        }
        // 返回 CompletableFuture 后请求线程立即释放，由 AI 线程池异步执行并回写响应
        return aiService.chatAsync(authorization, dto, me).thenApply(ApiResult::ok);
    }

    @GetMapping("/status")
    public ApiResult<Map<String, Object>> status() {
        return ApiResult.ok(aiService.status());
    }
}
