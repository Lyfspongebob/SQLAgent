package com.example.sqlagent.feedback;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class CompleteFeedbackRequest {
    @NotEmpty(message = "请选择要完成的反馈")
    @Size(max = 100, message = "一次最多完成 100 条反馈")
    private List<Long> feedbackIds;

    @NotBlank(message = "请填写改进说明")
    @Size(min = 5, max = 2000, message = "改进说明需在 5 到 2000 个字符之间")
    private String resolutionNote;
}
