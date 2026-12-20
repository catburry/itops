package com.itops.agent.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 服务熔断器：连续失败达到阈值后打开，冷却结束后放行一个半开探测请求。
 * 不依赖第三方库，状态保存在单实例内存中，足够当前单体部署使用。
 */
@Component
public class AiCircuitBreaker {

    private final int failureThreshold;
    private final long openMs;

    private int failures;
    private long openUntil;
    private boolean halfOpenProbe;

    public AiCircuitBreaker(@Value("${ai.failure-threshold:3}") int failureThreshold,
                            @Value("${ai.open-ms:30000}") long openMs) {
        this.failureThreshold = Math.max(failureThreshold, 1);
        this.openMs = Math.max(openMs, 1000);
    }

    /**
     * 是否放行本次请求。熔断打开期间快速失败；冷却结束只放行一个探测请求。
     */
    public synchronized boolean tryAcquire() {
        long now = System.currentTimeMillis();
        if (openUntil == 0) {
            return true;
        }
        if (now < openUntil || halfOpenProbe) {
            return false;
        }
        halfOpenProbe = true;
        return true;
    }

    public synchronized void onSuccess() {
        failures = 0;
        openUntil = 0;
        halfOpenProbe = false;
    }

    public synchronized void onFailure() {
        if (halfOpenProbe) {
            // 半开探测失败，立即重新熔断一个窗口
            halfOpenProbe = false;
            failures = 0;
            openUntil = System.currentTimeMillis() + openMs;
            return;
        }
        failures++;
        if (failures >= failureThreshold) {
            failures = 0;
            openUntil = System.currentTimeMillis() + openMs;
        }
    }

    public synchronized Map<String, Object> status() {
        long now = System.currentTimeMillis();
        String state = "CLOSED";
        long remaining = 0;
        if (openUntil != 0) {
            if (now < openUntil) {
                state = "OPEN";
                remaining = openUntil - now;
            } else {
                state = "HALF_OPEN";
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("state", state);
        data.put("failures", failures);
        data.put("openRemainingMs", remaining);
        return data;
    }
}
