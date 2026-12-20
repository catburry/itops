package com.itops.agent.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class TicketDetailVO extends TicketVO {

    private List<CommentVO> comments = new ArrayList<>();
}
