package com.itops.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 调用日志，记录问题、回答、工具、降级标记与耗时。
 */
@Data
@TableName("ai_chat_log")
public class AiChatLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String requestId;

    private Long userId;

    private Long ticketId;

    private String question;

    private String answer;

    private String toolsUsed;

    /** 0 正常 / 1 降级 */
    private Integer degraded;

    private Integer latencyMs;

    private LocalDateTime createTime;
}
