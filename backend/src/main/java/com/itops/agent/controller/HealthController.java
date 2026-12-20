package com.itops.agent.controller;

import com.itops.agent.common.ApiResult;
import com.itops.agent.mapper.SysUserMapper;
import com.itops.agent.mapper.TicketMapper;
import com.itops.agent.service.AiCircuitBreaker;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查，同时验证数据库连通性。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class HealthController {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SysUserMapper sysUserMapper;
    private final TicketMapper ticketMapper;
    private final AiCircuitBreaker aiCircuitBreaker;

    @GetMapping("/health")
    public ApiResult<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", "itops-backend");
        data.put("version", "0.1.0");
        data.put("time", LocalDateTime.now().format(FORMATTER));
        data.put("ai", aiCircuitBreaker.status());
        try {
            data.put("db", "UP");
            data.put("userCount", sysUserMapper.selectCount(null));
            data.put("ticketCount", ticketMapper.selectCount(null));
        } catch (Exception e) {
            data.put("db", "DOWN");
            data.put("dbError", e.getMessage());
        }
        return ApiResult.ok(data);
    }
}
