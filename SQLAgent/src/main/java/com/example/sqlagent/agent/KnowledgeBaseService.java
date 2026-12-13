package com.example.sqlagent.agent;

import com.example.sqlagent.analytics.UsageLedger;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.UpstreamServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class KnowledgeBaseService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseService.class);
    private static final int MAX_CONTEXT_LENGTH = 15_000;

    @Value("${zhipu.api-key}")
    private String apiKey;

    @Value("${zhipu.knowledge-base-id}")
    private String knowledgeBaseId;

    @Value("${zhipu.retrieval-url:https://open.bigmodel.cn/api/llm-application/open/knowledge/retrieve}")
    private String retrievalUrl;

    @Value("${zhipu.top-k:5}")
    private int topK;

    @Value("${zhipu.top-n:20}")
    private int topN;

    @Value("${zhipu.recall-method:mixed}")
    private String recallMethod;

    @Value("${zhipu.max-searches-per-turn:3}")
    private int maxSearches = 3;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    private final UsageLedger ledger;

    public KnowledgeBaseService(RestTemplate restTemplate, ObjectMapper objectMapper, UsageLedger ledger) {
        this.ledger = ledger;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 先通过知识库检索 API 获取真实切片，再把切片交给模型生成回答。
     *
     * <p>智谱对话 API 的 tools.retrieval 在部分模型/账号组合下会跳过检索，
     * 因此这里显式调用官方的 knowledge/retrieve 接口，避免模型直接使用自身知识回答。</p>
     */
    public KnowledgeBaseResult retrieve(long turnId, String query) {
        if (query == null || query.isBlank()) return KnowledgeBaseResult.empty();
        KnowledgeEvidence evidence = new KnowledgeEvidence();
        evidence.admit(query, null);
        return retrieve(turnId, query, evidence);
    }

    /** The caller admits a search before this method. Account for novelty on the same actual receipt. */
    public KnowledgeBaseResult retrieve(long turnId, String query, KnowledgeEvidence evidence) {
        UsageLedger.Attempt call = null;
        try {
            ObjectNode requestBody = objectMapper.createObjectNode();
            String requestId = UUID.randomUUID().toString();
            requestBody.put("request_id", requestId);
            requestBody.put("query", query.trim());
            requestBody.putArray("knowledge_ids").add(knowledgeBaseId);
            requestBody.put("top_k", clamp(topK, 1, 20));
            requestBody.put("top_n", clamp(topN, 1, 100));
            requestBody.put("recall_method", normalizedRecallMethod());
            requestBody.put("rerank_status", 0);

            log.info("检索知识库: knowledgeId={}, queryLength={}", knowledgeBaseId, query.length());
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(apiKey);
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<String> entity = new HttpEntity<>(objectMapper.writeValueAsString(requestBody), headers);
            call = ledger.begin(turnId, "ZHIPU", "RETRIEVAL", null, requestId);
            String response = restTemplate.postForObject(retrievalUrl, entity, String.class);
            if (response == null || response.isBlank()) throw new KnowledgeBaseException("知识库接口返回空响应");
            JsonNode responseJson = objectMapper.readTree(response);

            int code = responseJson.path("code").asInt(200);
            if (code != 200) {
                throw new KnowledgeBaseException(
                        "知识库检索失败: " + responseMessage(responseJson, code));
            }

            JsonNode data = responseJson.path("data");
            if (!data.isArray()) throw new KnowledgeBaseException("知识库响应缺少片段列表");

            List<KnowledgeBaseResult.Source> sources = new ArrayList<>();
            Set<String> seenTexts = new LinkedHashSet<>();
            for (JsonNode item : data) {
                String text = item.path("text").asText("").trim();
                String normalized = KnowledgeEvidence.normalize(text);
                if (normalized.isEmpty() || !seenTexts.add(normalized)) {
                    continue;
                }
                String documentName = item.path("metadata").path("doc_name").asText("未命名文档");
                double score = item.path("score").asDouble(0);
                sources.add(new KnowledgeBaseResult.Source(documentName, text, score));
            }

            int fresh = evidence.merge(sources, clamp(maxSearches, 1, 6));
            if (sources.isEmpty()) {
                ledger.retrieval(call, "MISS", data.size(), 0, fresh);
                return KnowledgeBaseResult.empty();
            }

            String context = buildContext(sources);
            log.info("知识库召回完成: knowledgeId={}, sourceCount={}, contextLength={}",
                    knowledgeBaseId, sources.size(), context.length());
            ledger.retrieval(call, "HIT", data.size(), sources.size(), fresh);
            return new KnowledgeBaseResult(true, context, sources);
        } catch (Exception e) {
            evidence.close(StopReason.KNOWLEDGE_FAILED);
            if (call != null) ledger.retrieval(call, "FAILED", null, null, null);
            if (e instanceof KnowledgeBaseException knowledgeFailure) throw knowledgeFailure;
            log.error("知识库检索请求失败: knowledgeId={}, error={}", knowledgeBaseId, e.getMessage(), e);
            throw new KnowledgeBaseException("知识库检索请求失败: " + errorMessage(e), e);
        }
    }

    private String buildContext(List<KnowledgeBaseResult.Source> sources) {
        StringBuilder context = new StringBuilder();
        int index = 1;
        for (KnowledgeBaseResult.Source source : sources) {
            String header = "【片段 " + index + "｜文档：" + source.documentName() + "】\n";
            int remaining = MAX_CONTEXT_LENGTH - context.length() - header.length();
            if (remaining <= 0) {
                break;
            }

            String text = source.text();
            if (text.length() > remaining) {
                text = text.substring(0, remaining) + "…";
            }
            context.append(header).append(text).append("\n\n");
            index++;
        }
        return context.toString().trim();
    }

    private String normalizedRecallMethod() {
        String method = recallMethod == null ? "mixed" : recallMethod.trim().toLowerCase();
        return switch (method) {
            case "embedding", "keyword", "mixed" -> method;
            default -> "mixed";
        };
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String responseMessage(JsonNode responseJson, int code) {
        String message = responseJson.path("message").asText("").trim();
        return message.isEmpty() ? "HTTP/业务码 " + code : message;
    }

    private String errorMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    public static class KnowledgeBaseException extends UpstreamServiceException {
        public KnowledgeBaseException(String message) {
            super(ErrorCode.KNOWLEDGE_BASE_UNAVAILABLE, message);
        }

        public KnowledgeBaseException(String message, Throwable cause) {
            super(ErrorCode.KNOWLEDGE_BASE_UNAVAILABLE, message, cause);
        }
    }
}
