package com.itops.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工单。
 */
@Data
@TableName("ticket")
public class Ticket {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String ticketNo;

    /** AI 建单幂等键，人工建单为空 */
    private String requestId;

    private String title;

    private String content;

    /** NETWORK / HARDWARE / SOFTWARE / ACCOUNT / OTHER */
    private String category;

    /** LOW / MEDIUM / HIGH / URGENT */
    private String priority;

    /** PENDING / IN_PROGRESS / RESOLVED / CLOSED */
    private String status;

    private Long creatorId;

    private Long assigneeId;

    private String aiSummary;

    private String aiCategory;

    private LocalDateTime resolveTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
