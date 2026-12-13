package com.example.sqlagent.agent;

import com.example.sqlagent.attachment.AttachmentKind;
import com.example.sqlagent.attachment.AttachmentPayload;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.sqlagent.analytics.UsageLedger;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class DeepSeekServiceAttachmentTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DeepSeekService service = new DeepSeekService(
            mock(RestTemplate.class),
            objectMapper, mock(UsageLedger.class)
    );

    @Test
    void buildsImageDataUrlAndTextAttachmentWithoutSendingLegacyPrompt()
            throws Exception {
        byte[] imageBytes = "fake-image".getBytes(StandardCharsets.UTF_8);
        List<AttachmentPayload> attachments = List.of(
                new AttachmentPayload(
                        "schema.png",
                        "image/png",
                        AttachmentKind.IMAGE,
                        imageBytes,
                        null
                ),
                new AttachmentPayload(
                        "rules.md",
                        "text/markdown",
                        AttachmentKind.TEXT,
                        "rules".getBytes(StandardCharsets.UTF_8),
                        "统计时排除旁听学生"
                )
        );

        Map<String, Object> message =
                service.userMessageWithAttachments("分析这些附件", attachments);
        JsonNode content = objectMapper.valueToTree(message.get("content"));

        assertTrue(content.isArray());
        assertEquals("text", content.path(0).path("type").asText());
        assertTrue(content.path(0).path("text").asText()
                .contains("统计时排除旁听学生"));
        assertTrue(content.path(0).path("text").asText()
                .contains("<attachment name=\"rules.md\">"));
        assertEquals("image_url", content.path(1).path("type").asText());
        assertTrue(content.path(1).path("image_url").path("url").asText()
                .startsWith("data:image/png;base64,"));
    }
}
