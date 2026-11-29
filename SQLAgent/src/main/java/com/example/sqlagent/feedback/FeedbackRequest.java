package com.example.sqlagent.feedback;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class FeedbackRequest {
    @NotBlank(message = "请选择反馈类型")
    @Size(max = 32, message = "反馈类型不合法")
    private String category;

    @NotBlank(message = "反馈内容不能为空")
    @Size(min = 5, max = 4000, message = "反馈内容需在 5 到 4000 个字符之间")
    private String content;

    @Size(max = 120, message = "联系方式不能超过 120 个字符")
    private String contact;
}
