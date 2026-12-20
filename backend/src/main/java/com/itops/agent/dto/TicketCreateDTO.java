package com.itops.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TicketCreateDTO {

    @NotBlank(message = "请填写工单标题")
    @Size(max = 200, message = "标题不能超过 200 字")
    private String title;

    @NotBlank(message = "请描述遇到的问题")
    private String content;

    /** NETWORK / HARDWARE / SOFTWARE / ACCOUNT / OTHER */
    private String category;

    /** LOW / MEDIUM / HIGH / URGENT */
    private String priority;

    /** 幂等键：AI 建单时由 Python 侧按「用户 + 原始指令」生成，重复回调返回原工单 */
    @Size(max = 64, message = "幂等键过长")
    private String requestId;
}
