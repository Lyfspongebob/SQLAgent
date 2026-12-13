package com.example.sqlagent.agent;

import com.example.sqlagent.analytics.UsageLedger;
import org.springframework.web.client.RestClientResponseException;
import com.example.sqlagent.attachment.AttachmentPayload;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.UpstreamServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class DeepSeekService {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekService.class);

    @Value("${deepseek.api-key}")
    private String apiKey;

    @Value("${deepseek.api-url}")
    private String apiUrl;

    @Value("${deepseek.model}")
    private String model;

    @Value("${deepseek.max-output-tokens:4096}")
    private int maxOutputTokens = 4_096;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    private final UsageLedger ledger;

    public DeepSeekService(RestTemplate restTemplate, ObjectMapper objectMapper, UsageLedger ledger) {
        this.ledger = ledger;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 纯文本模型调用，当前只用于生成滚动摘要等内部控制面任务。
     * 用户对话和工具循环统一走 {@link #completeWithTools}，以保留 tool_calls 与 token usage。
     */
    public String chat(long turnId, List<Map<String, String>> messages, double temperature) {
        List<Map<String, Object>> richMessages = new ArrayList<>();
        for (Map<String, String> message : messages) {
            Map<String, Object> rich = new LinkedHashMap<>();
            rich.put("role", message.get("role"));
            rich.put("content", message.get("content"));
            richMessages.add(rich);
        }
        return chatRich(turnId, richMessages, temperature);
    }

    /**
     * 发送一次支持 function calling 的模型请求。
     *
     * <p>这里不做工具执行，只负责：
     * 1. 保留多模态消息结构；
     * 2. 解析模型给出的 tool_calls；
     * 3. 返回 API 的真实 token usage，供 Agent Run 和上下文快照审计。</p>
     */
    public AgentCompletion completeWithTools(
            long turnId,
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            double temperature
    ) {
        try {
            ObjectNode requestBody = buildRequestBody(
                    messages,
                    tools,
                    temperature
            );
            // V4 thinking + tools requires replaying the full provider reasoning of earlier assistant
            // messages. This agent deliberately stores compact history, not reasoning, and a forced
            // retrieval inserts a client-side tool call. Use non-thinking only when replay is needed.
            boolean offeringTools = tools != null && !tools.isEmpty();
            boolean replaysHistory = messages.stream().anyMatch(m -> "tool".equals(m.get("role"))
                    || ("assistant".equals(m.get("role")) && (offeringTools || m.get("tool_calls") != null)));
            if (replaysHistory && model != null && (model.startsWith("deepseek-v4-") || model.equals("deepseek-flash"))) {
                requestBody.putObject("thinking").put("type", "disabled");
            }
            JsonNode responseJson = post(turnId, offeringTools ? "DECISION" : "FINAL_ANSWER", requestBody);
            JsonNode message = responseJson
                    .path("choices")
                    .path(0)
                    .path("message");

            String content = message.path("content").isTextual()
                    ? message.path("content").asText()
                    : null;
            List<AgentToolCall> toolCalls = new ArrayList<>();
            JsonNode calls = message.path("tool_calls");
            if (calls.isArray()) {
                for (JsonNode call : calls) {
                    JsonNode function = call.path("function");
                    toolCalls.add(new AgentToolCall(
                            call.path("id").asText(),
                            function.path("name").asText(),
                            function.path("arguments").asText("{}"),
                            call.path("type").asText("function")
                    ));
                }
            }
            JsonNode usage = responseJson.path("usage");
            return new AgentCompletion(
                    content,
                    toolCalls,
                    new TokenUsage(
                            reportedInt(usage, "prompt_tokens"),
                            reportedInt(usage, "completion_tokens"),
                            reportedInt(usage, "total_tokens")
                    )
            );
        } catch (Exception exception) {
            log.error("调用DeepSeek Agent API失败: {}",
                    exception.getMessage(), exception);
            throw new UpstreamServiceException(
                    ErrorCode.DEEPSEEK_UNAVAILABLE,
                    "调用DeepSeek Agent API失败: " + exception.getMessage(),
                    exception
            );
        }
    }

    private String chatRich(long turnId, List<Map<String, Object>> messages, double temperature) {
        try {
            ObjectNode requestBody = buildRequestBody(
                    messages,
                    List.of(),
                    temperature
            );
            JsonNode responseJson = post(turnId, "SUMMARY", requestBody);

            JsonNode content = responseJson
                    .path("choices")
                    .path(0)
                    .path("message")
                    .path("content");
            if (!content.isTextual() || content.asText().isBlank()) {
                throw new IllegalStateException("模型响应中没有可用的回复内容");
            }
            return content.asText();
        } catch (Exception exception) {
            log.error("调用DeepSeek API失败: {}", exception.getMessage(), exception);
            throw new UpstreamServiceException(
                    ErrorCode.DEEPSEEK_UNAVAILABLE,
                    "调用DeepSeek API失败: " + exception.getMessage(),
                    exception
            );
        }
    }

    private ObjectNode buildRequestBody(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            double temperature
    ) {
        // messages 同时支持普通文本 content 和 JsonNode 多模态 content。
        // tool_calls / tool_call_id 必须保持原字段名，否则 function calling 会中断。
        ObjectNode requestBody = objectMapper.createObjectNode();
        requestBody.put("model", model);

        ArrayNode messagesArray = requestBody.putArray("messages");
        for (Map<String, Object> message : messages) {
            ObjectNode messageNode = messagesArray.addObject();
            messageNode.put("role", String.valueOf(message.get("role")));

            Object content = message.get("content");
            if (content instanceof JsonNode jsonContent) {
                messageNode.set("content", jsonContent);
            } else if (content != null) {
                messageNode.put("content", String.valueOf(content));
            }

            Object toolCalls = message.get("tool_calls");
            if (toolCalls != null) {
                messageNode.set(
                        "tool_calls",
                        objectMapper.valueToTree(toolCalls)
                );
            }

            Object toolCallId = message.get("tool_call_id");
            if (toolCallId != null) {
                messageNode.put("tool_call_id", String.valueOf(toolCallId));
            }
        }

        requestBody.put("temperature", temperature);
        requestBody.put("max_tokens", Math.max(256, maxOutputTokens));
        if (tools != null && !tools.isEmpty()) {
            requestBody.set("tools", objectMapper.valueToTree(tools));
        }
        return requestBody;
    }

    private JsonNode post(long turnId, String purpose, ObjectNode requestBody) throws Exception {
        org.springframework.http.HttpHeaders headers =
                new org.springframework.http.HttpHeaders();
        headers.set("Authorization", "Bearer " + apiKey);
        headers.set("Content-Type", "application/json");

        org.springframework.http.HttpEntity<String> entity =
                new org.springframework.http.HttpEntity<>(
                        objectMapper.writeValueAsString(requestBody),
                        headers
                );

        var attempt = ledger.begin(turnId, "DEEPSEEK", purpose, model, null);
        JsonNode json;
        try {
            json = objectMapper.readTree(restTemplate.postForObject(apiUrl, entity, String.class));
        } catch (Exception failure) {
            // Some HTTP error bodies also carry a usage receipt. Never store the raw body.
            JsonNode error = null;
            if (failure instanceof RestClientResponseException upstream) {
                try { error = objectMapper.readTree(upstream.getResponseBodyAsString()); }
                catch (Exception ignored) { /* No parseable receipt. */ }
            }
            ledger.deepSeek(attempt, error, true, purpose);
            throw failure;
        }
        boolean invalid = json == null || !json.path("choices").isArray() || json.path("choices").isEmpty();
        JsonNode message = invalid ? null : json.path("choices").path(0).path("message");
        // A decision that immediately answers is one real call, not a decision plus an invented call.
        boolean answered = !invalid && message.path("tool_calls").isEmpty()
                && message.path("content").isTextual() && !message.path("content").asText().isBlank();
        ledger.deepSeek(attempt, json, invalid, "DECISION".equals(purpose) && answered ? "FINAL_ANSWER" : purpose);
        if (invalid) throw new IllegalStateException("模型响应中没有 choices");
        return json;
    }

    private Map<String, Object> textMessage(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    public Map<String, Object> userMessageWithAttachments(
            String userText,
            List<AttachmentPayload> attachments
    ) {
        // 文本附件放入带 attachment 边界的 content；图片转换为 OpenAI 兼容 data URL。
        // Base64 只存在于当前请求，不进入上下文快照和聊天消息正文。
        List<AttachmentPayload> safeAttachments = attachments == null
                ? List.of()
                : attachments;
        List<AttachmentPayload> images = safeAttachments.stream()
                .filter(AttachmentPayload::isImage)
                .toList();

        String text = appendTextAttachments(
                Objects.requireNonNullElse(userText, ""),
                safeAttachments
        );

        if (images.isEmpty()) {
            return textMessage("user", text);
        }

        ArrayNode content = objectMapper.createArrayNode();
        ObjectNode textPart = content.addObject();
        textPart.put("type", "text");
        textPart.put("text", text + "\n\n已附带 " + images.size() + " 张图片。");

        for (AttachmentPayload image : images) {
            String dataUrl = "data:" + image.contentType()
                    + ";base64,"
                    + Base64.getEncoder().encodeToString(image.bytes());
            ObjectNode imagePart = content.addObject();
            imagePart.put("type", "image_url");
            imagePart.putObject("image_url").put("url", dataUrl);
        }

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", content);
        return message;
    }

    private String appendTextAttachments(
            String userText,
            List<AttachmentPayload> attachments
    ) {
        StringBuilder text = new StringBuilder(userText);
        for (AttachmentPayload attachment : attachments) {
            if (attachment.kind()
                    != com.example.sqlagent.attachment.AttachmentKind.TEXT) {
                continue;
            }

            text.append("\n\n<attachment name=\"")
                    .append(escapeAttribute(attachment.name()))
                    .append("\">\n")
                    .append(Objects.requireNonNullElse(attachment.textContent(), ""))
                    .append("\n</attachment>");
        }
        return text.toString();
    }

    private String escapeAttribute(String value) {
        return Objects.requireNonNullElse(value, "attachment")
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    public record AgentCompletion(
            String content,
            List<AgentToolCall> toolCalls,
            TokenUsage usage
    ) {
        public AgentCompletion(
                String content,
                List<AgentToolCall> toolCalls
        ) {
            this(content, toolCalls, TokenUsage.empty());
        }

        public AgentCompletion {
            toolCalls = toolCalls == null
                    ? List.of()
                    : List.copyOf(toolCalls);
            usage = usage == null ? TokenUsage.empty() : usage;
        }
    }

    public record AgentToolCall(
            String id,
            String name,
            String arguments,
            String type
    ) {
    }

    private static Integer reportedInt(JsonNode usage, String field) {
        Long value = UsageLedger.reportedTokens(usage, field);
        return value == null || value > Integer.MAX_VALUE ? null : value.intValue();
    }

    public record TokenUsage(
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens
    ) {
        public static TokenUsage empty() {
            return new TokenUsage(null, null, null);
        }
    }

    public String modelName() {
        return model;
    }
}
