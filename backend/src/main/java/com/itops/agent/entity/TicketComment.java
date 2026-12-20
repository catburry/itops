package com.itops.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工单沟通记录。
 */
@Data
@TableName("ticket_comment")
public class TicketComment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ticketId;

    /** 0 表示 AI */
    private Long userId;

    private String content;

    /** COMMENT / AI / STATUS */
    private String type;

    private LocalDateTime createTime;
}
