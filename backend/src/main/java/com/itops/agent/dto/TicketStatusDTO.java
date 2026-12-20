package com.itops.agent.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TicketStatusDTO {

    /** IN_PROGRESS / RESOLVED / CLOSED / PENDING */
    @NotBlank(message = "请选择目标状态")
    private String status;
}
