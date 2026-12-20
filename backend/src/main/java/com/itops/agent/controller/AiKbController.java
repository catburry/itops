package com.itops.agent.controller;

import com.itops.agent.common.ApiResult;
import com.itops.agent.dto.KbDocumentDTO;
import com.itops.agent.service.AiService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 知识库管理接口：前端只访问 Java，由 Java 代理 Python。
 * 查询对所有登录用户开放，新增 / 删除 / 重建仅管理员与运维可用。
 */
@RestController
@RequestMapping("/api/ai/kb")
@RequiredArgsConstructor
public class AiKbController {

    private final AiService aiService;

    @GetMapping("/documents")
    public ApiResult<Map<String, Object>> documents() {
        return ApiResult.ok(aiService.kbDocuments());
    }

    @PostMapping("/documents")
    public ApiResult<Map<String, Object>> create(@Valid @RequestBody KbDocumentDTO dto) {
        return ApiResult.ok(aiService.kbCreate(dto));
    }

    @DeleteMapping("/documents/{docId}")
    public ApiResult<Map<String, Object>> delete(@PathVariable String docId) {
        return ApiResult.ok(aiService.kbDelete(docId));
    }

    @PostMapping("/reindex")
    public ApiResult<Map<String, Object>> reindex() {
        return ApiResult.ok(aiService.kbReindex());
    }
}
