package com.itops.agent.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工单列表 / 详情展示对象。
 */
@Data
public class TicketVO {

    private Long id;

    private String ticketNo;

    private String title;

    private String content;

    private String category;

    private String priority;

    private String status;

    private Long creatorId;

    private String creatorName;

    private Long assigneeId;

    private String assigneeName;

    private String aiSummary;

    private LocalDateTime resolveTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
