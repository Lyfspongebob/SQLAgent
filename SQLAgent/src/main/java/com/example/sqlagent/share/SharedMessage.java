package com.example.sqlagent.share;

import com.example.sqlagent.dto.AttachmentResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SharedMessage {
    private Long id;
    private String role;
    private String content;
    private String sqlGenerated;
    private List<Map<String, Object>> sqlResults;
    private Boolean sqlExecutionSuccess;
    private Boolean fromKnowledgeBase;
    private List<AttachmentResponse> attachments;
    private String createTime;
}
