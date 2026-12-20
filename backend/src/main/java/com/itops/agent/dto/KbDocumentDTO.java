package com.itops.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 知识库文档新增请求，字段校验与 Python 服务保持一致。
 */
@Data
public class KbDocumentDTO {

    @NotBlank(message = "标题不能为空")
    @Size(max = 255, message = "标题不能超过 255 字")
    private String title;

    @NotBlank(message = "内容不能为空")
    @Size(min = 10, max = 20000, message = "内容长度需在 10 到 20000 字之间")
    private String content;

    /** NETWORK / HARDWARE / SOFTWARE / ACCOUNT / OTHER */
    private String category;

    private String source;
}
