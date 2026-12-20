package com.itops.agent.vo;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * AI 对话结果：既用于反序列化 Python 响应（snake_case），也作为统一返回给前端的结构（camelCase）。
 * 字段按需保留 Map，避免为执行轨迹过度建模。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiChatResult {

    @JsonAlias("session_id")
    private String sessionId;

    private String reply;

    private Map<String, Object> intent;

    @JsonAlias("tool_call")
    private Map<String, Object> toolCall;

    private List<Map<String, Object>> steps;

    @JsonAlias("elapsed_ms")
    private Long elapsedMs;

    private String model;

    private Boolean degraded;

    /** 知识库引用片段：title / source / category / score / content */
    private List<Map<String, Object>> sources;

    /** milvus / memory / empty / none */
    @JsonAlias("kb_mode")
    private String kbMode;

    /** python：Python 服务返回；fallback：Java 本地降级 */
    private String source;
}
