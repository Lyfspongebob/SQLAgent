package com.example.sqlagent.chat;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@Component
@ConfigurationProperties(prefix = "chat.retention")
public class ConversationRetentionProperties {

    private boolean enabled = true;

    @Min(1)
    private long days = 14;

    @Min(1)
    private int batchSize = 100;

    @Min(1)
    private int maxBatchesPerRun = 20;

    @NotBlank
    private String zone = "Asia/Shanghai";
}
