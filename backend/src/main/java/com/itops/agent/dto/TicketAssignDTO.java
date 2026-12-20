package com.itops.agent.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TicketAssignDTO {

    @NotNull(message = "请选择处理人")
    private Long assigneeId;
}
