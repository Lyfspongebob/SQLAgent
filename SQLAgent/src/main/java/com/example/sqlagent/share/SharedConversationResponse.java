package com.example.sqlagent.share;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SharedConversationResponse {
    private Long id;
    private String token;
    private String title;
    private LocalDateTime sharedAt;
    private Long viewCount;
    private List<SharedMessage> messages;
}
