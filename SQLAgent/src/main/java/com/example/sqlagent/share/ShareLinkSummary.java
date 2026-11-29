package com.example.sqlagent.share;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShareLinkSummary {
    private Long id;
    private String token;
    private String title;
    private Integer messageCount;
    private Long viewCount;
    private LocalDateTime createTime;
}
