package com.itops.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 前端 AI 助手提问。
 */
@Data
public class AiChatDTO {

    @NotBlank(message = "请输入问题")
    @Size(max = 1000, message = "问题最多 1000 字")
    private String message;

    @Size(max = 64, message = "会话标识过长")
    private String sessionId;
}
