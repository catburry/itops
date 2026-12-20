package com.itops.agent.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态流转白名单：只验证规则本身，不依赖数据库与登录态。
 */
class TicketStatusTransitionTest {

    @Test
    void allowsTransitionsInWhitelist() {
        assertTrue(TicketService.canTransit("PENDING", "IN_PROGRESS"));
        assertTrue(TicketService.canTransit("PENDING", "CLOSED"));
        assertTrue(TicketService.canTransit("IN_PROGRESS", "PENDING"));
        assertTrue(TicketService.canTransit("RESOLVED", "IN_PROGRESS"));
        assertTrue(TicketService.canTransit("RESOLVED", "CLOSED"));
    }

    @Test
    void rejectsTransitionsOutOfWhitelist() {
        assertFalse(TicketService.canTransit("CLOSED", "PENDING"));
        assertFalse(TicketService.canTransit("CLOSED", "IN_PROGRESS"));
        assertFalse(TicketService.canTransit("PENDING", "UNKNOWN"));
        assertFalse(TicketService.canTransit("UNKNOWN", "CLOSED"));
    }
}
