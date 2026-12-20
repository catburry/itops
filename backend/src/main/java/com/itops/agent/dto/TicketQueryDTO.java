package com.itops.agent.dto;

import lombok.Data;

@Data
public class TicketQueryDTO {

    private long page = 1;

    private long size = 10;

    /** 状态筛选，空表示全部 */
    private String status;

    /** 标题或内容关键字 */
    private String keyword;

    /** 运维侧勾选后只看自己创建的 */
    private Boolean mine;
}
