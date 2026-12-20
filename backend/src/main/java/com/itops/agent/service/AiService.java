package com.itops.agent.service;

import com.itops.agent.common.BusinessException;
import com.itops.agent.dto.AiChatDTO;
import com.itops.agent.dto.KbDocumentDTO;
import com.itops.agent.entity.AiChatLog;
import com.itops.agent.entity.SysUser;
import com.itops.agent.mapper.AiChatLogMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.AiChatResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * AI 对话代理：把当前登录身份与 token 透传给 Python 服务。
 * Python 超时或连续失败时由熔断器快速失败，返回可操作的降级话术而不是 500。
 * 真实调用提交到独立线程池，避免慢调用占满 Tomcat 请求线程。
 */
@Slf4j
@Service
public class AiService {

    /** 异步等待上限，需大于 RestClient 的读超时，避免正常慢请求被提前打断。 */
    private static final long ASYNC_TIMEOUT_SECONDS = 35;

    private final RestClient aiRestClient;
    private final AiCircuitBreaker circuitBreaker;
    private final AiChatLogMapper chatLogMapper;
    private final CurrentUser currentUser;
    private final ThreadPoolTaskExecutor aiTaskExecutor;

    @Value("${ai.base-url:http://127.0.0.1:8000}")
    private String baseUrl;

    public AiService(RestClient aiRestClient,
                     AiCircuitBreaker circuitBreaker,
                     AiChatLogMapper chatLogMapper,
                     CurrentUser currentUser,
                     @Qualifier("aiTaskExecutor") ThreadPoolTaskExecutor aiTaskExecutor) {
        this.aiRestClient = aiRestClient;
        this.circuitBreaker = circuitBreaker;
        this.chatLogMapper = chatLogMapper;
        this.currentUser = currentUser;
        this.aiTaskExecutor = aiTaskExecutor;
    }

    /**
     * 提交到独立线程池执行，Web 线程立即归还。
     * 线程池拒绝或执行超时时返回降级结果，而不是让请求一直挂着。
     */
    public CompletableFuture<AiChatResult> chatAsync(String authorization, AiChatDTO dto, SysUser me) {
        try {
            return CompletableFuture.supplyAsync(() -> chatSync(authorization, dto, me), aiTaskExecutor)
                    .orTimeout(ASYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .exceptionally(ex -> {
                        log.warn("AI 调用超时或执行异常：{}", ex.getMessage());
                        return fallback("AI 响应超时", newRequestId());
                    });
        } catch (RejectedExecutionException e) {
            log.warn("AI 线程池已满，本次请求直接降级：{}", e.getMessage());
            return CompletableFuture.completedFuture(fallback("AI 服务繁忙，请稍后重试", newRequestId()));
        }
    }

    private AiChatResult chatSync(String authorization, AiChatDTO dto, SysUser me) {
        String requestId = newRequestId();
        long started = System.currentTimeMillis();

        AiChatResult result;
        if (!circuitBreaker.tryAcquire()) {
            result = fallback("AI 服务暂不可用（熔断保护中）", requestId);
        } else {
            try {
                result = callPython(authorization, dto, me);
                circuitBreaker.onSuccess();
            } catch (Exception e) {
                circuitBreaker.onFailure();
                log.warn("调用 Python AI 服务失败：{}", e.getMessage());
                result = fallback("AI 服务调用失败", requestId);
            }
        }

        int latency = (int) (System.currentTimeMillis() - started);
        saveLog(requestId, me, dto, result, latency);
        return result;
    }

    private String newRequestId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private AiChatResult callPython(String authorization, AiChatDTO dto, SysUser me) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", dto.getMessage());
        body.put("session_id", dto.getSessionId());
        body.put("user_id", me.getId());
        body.put("user_name", displayName(me));
        body.put("role", me.getRole());

        RestClient.RequestBodySpec spec = aiRestClient.post().uri("/api/v1/chat");
        if (StringUtils.hasText(authorization)) {
            spec = spec.header("Authorization", authorization);
        }
        AiChatResult remote = spec.body(body).retrieve().body(AiChatResult.class);
        if (remote == null) {
            throw new IllegalStateException("AI 服务返回空响应");
        }
        remote.setSource("python");
        if (remote.getDegraded() == null) {
            remote.setDegraded(false);
        }
        return remote;
    }

    private AiChatResult fallback(String reason, String requestId) {
        AiChatResult result = new AiChatResult();
        result.setSessionId(requestId);
        result.setSource("fallback");
        result.setDegraded(true);
        result.setElapsedMs(0L);
        result.setSteps(List.of());
        result.setSources(List.of());
        result.setKbMode("none");

        Map<String, Object> intent = new LinkedHashMap<>();
        intent.put("intent", "DEGRADED");
        intent.put("confidence", 0);
        intent.put("reason", reason);
        intent.put("source", "fallback");
        result.setIntent(intent);

        result.setReply("智能助手暂时不可用，已自动降级：" + reason
                + "。你可以点击右上角「新建工单」手工提交，或稍后重试。");
        return result;
    }

    private void saveLog(String requestId, SysUser me, AiChatDTO dto, AiChatResult result, int latency) {
        try {
            AiChatLog chatLog = new AiChatLog();
            chatLog.setRequestId(requestId);
            chatLog.setUserId(me.getId());
            chatLog.setQuestion(dto.getMessage());
            chatLog.setAnswer(result.getReply());
            chatLog.setDegraded(Boolean.TRUE.equals(result.getDegraded()) ? 1 : 0);
            chatLog.setLatencyMs(latency);

            Map<String, Object> toolCall = result.getToolCall();
            if (toolCall != null) {
                Object name = toolCall.get("name");
                chatLog.setToolsUsed(name == null ? null : String.valueOf(name));
                chatLog.setTicketId(extractTicketId(toolCall));
            }
            chatLogMapper.insert(chatLog);
        } catch (Exception e) {
            // 日志失败不能影响对话主流程
            log.warn("写入 ai_chat_log 失败：{}", e.getMessage());
        }
    }

    private Long extractTicketId(Map<String, Object> toolCall) {
        Object data = toolCall.get("result");
        if (!(data instanceof Map<?, ?> result)) {
            return null;
        }
        Object id = result.get("id");
        if (id instanceof Number number) {
            return number.longValue();
        }
        if (id instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String displayName(SysUser user) {
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    public Map<String, Object> status() {
        Map<String, Object> data = new LinkedHashMap<>(circuitBreaker.status());
        data.put("baseUrl", baseUrl);
        try {
            data.put("kb", kbRequest(HttpMethod.GET, "/api/v1/kb/status", null));
        } catch (Exception e) {
            Map<String, Object> kb = new LinkedHashMap<>();
            kb.put("mode", "unavailable");
            kb.put("error", e.getMessage());
            data.put("kb", kb);
        }
        return data;
    }

    // ---------- 知识库代理：写操作仅管理员 / 运维可用 ----------

    /**
     * 知识库运行概况，供统计看板使用。Python 不可用时返回 available=false 而不是抛异常。
     */
    public Map<String, Object> kbStatus() {
        try {
            Map<String, Object> data = new LinkedHashMap<>(kbRequest(HttpMethod.GET, "/api/v1/kb/status", null));
            data.putIfAbsent("available", true);
            return data;
        } catch (Exception e) {
            Map<String, Object> kb = new LinkedHashMap<>();
            kb.put("available", false);
            kb.put("mode", "unavailable");
            kb.put("documents", 0);
            kb.put("chunks", 0);
            kb.put("message", e.getMessage());
            return kb;
        }
    }

    public Map<String, Object> kbDocuments() {
        return kbRequest(HttpMethod.GET, "/api/v1/kb/documents", null);
    }

    public Map<String, Object> kbCreate(KbDocumentDTO dto) {
        requireStaff();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", dto.getTitle());
        body.put("content", dto.getContent());
        body.put("category", dto.getCategory());
        body.put("source", dto.getSource());
        return kbRequest(HttpMethod.POST, "/api/v1/kb/documents", body);
    }

    public Map<String, Object> kbDelete(String docId) {
        requireStaff();
        return kbRequest(HttpMethod.DELETE, "/api/v1/kb/documents/" + docId, null);
    }

    public Map<String, Object> kbReindex() {
        requireStaff();
        return kbRequest(HttpMethod.POST, "/api/v1/kb/reindex", new LinkedHashMap<>());
    }

    private void requireStaff() {
        if (!currentUser.isStaff()) {
            throw new BusinessException(403, "只有管理员或运维可以维护知识库");
        }
    }

    /** 统一代理 Python 知识库接口，失败转成 503 由全局异常处理。 */
    private Map<String, Object> kbRequest(HttpMethod method, String path, Object body) {
        try {
            RestClient.RequestBodySpec spec = aiRestClient.method(method).uri(path);
            if (body != null) {
                spec = spec.body(body);
            }
            Map<String, Object> data = spec.retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            return data == null ? Map.of() : data;
        } catch (Exception e) {
            log.warn("代理知识库接口失败 {} {}：{}", method, path, e.getMessage());
            throw new BusinessException(503, "知识库服务暂不可用：" + e.getMessage());
        }
    }
}
