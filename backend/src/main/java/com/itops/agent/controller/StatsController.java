package com.itops.agent.controller;

import com.itops.agent.common.ApiResult;
import com.itops.agent.service.StatsService;
import com.itops.agent.vo.StatsOverviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统计看板接口，所有登录用户可访问，数据范围由服务层按角色过滤。
 */
@RestController
@RequestMapping("/api/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;

    @GetMapping("/overview")
    public ApiResult<StatsOverviewVO> overview() {
        return ApiResult.ok(statsService.overview());
    }
}
