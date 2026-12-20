package com.itops.agent.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CommentVO {

    private Long id;

    private Long userId;

    private String userName;

    private String content;

    /** COMMENT / AI / STATUS */
    private String type;

    private LocalDateTime createTime;
}
