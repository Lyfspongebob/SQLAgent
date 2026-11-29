package com.example.sqlagent.share;

import lombok.Data;

import java.util.List;

@Data
public class CreateShareRequest {
    private Long sessionId;
    private List<Long> messageIds;
}
