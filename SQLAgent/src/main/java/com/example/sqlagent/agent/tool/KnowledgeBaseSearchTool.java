package com.example.sqlagent.agent.tool;

import com.example.sqlagent.agent.KnowledgeBaseResult;
import com.example.sqlagent.agent.KnowledgeBaseService;
import com.example.sqlagent.agent.StopReason;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class KnowledgeBaseSearchTool implements AgentTool {
    private final KnowledgeBaseService knowledgeBaseService;
    private final ObjectMapper objectMapper;
    private final String corpusDescription;

    public KnowledgeBaseSearchTool(
            KnowledgeBaseService knowledgeBaseService,
            ObjectMapper objectMapper,
            @Value("${zhipu.knowledge-base-description:}") String description
    ) {
        this.knowledgeBaseService = knowledgeBaseService;
        this.objectMapper = objectMapper;
        String brief = description.strip().replaceAll("(?U)\\s+", " ");
        this.corpusDescription = brief.isEmpty() ? "检索管理员配置的应用参考资料。"
                : brief.substring(0, brief.offsetByCodePoints(0, Math.min(240, brief.codePointCount(0, brief.length()))));
    }

    @Override
    public String name() {
        return "search_knowledge_base";
    }

    @Override
    public String description() {
        return "资料范围：" + corpusDescription
                + " 使用时先查一次，看过片段后只为具体缺口补查；会话附件用会话文档工具。";
    }

    @Override
    public ObjectNode parameters(ObjectMapper mapper) {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode query = properties.putObject("query");
        query.put("type", "string");
        query.put("description", "首查覆盖用户问题；补查只针对缺失的事实");
        properties.putObject("gap").put("type", "string")
                .put("description", "首查可省略；补查必填：已有片段尚未回答的具体事实，不是另一种问法");
        schema.putArray("required").add("query");
        return schema;
    }

    @Override
    public AgentToolResult execute(
            AgentToolContext context,
            JsonNode arguments
    ) {
        String query = arguments.path("query").isTextual() ? arguments.path("query").textValue() : "";
        if (query.isBlank()) {
            return AgentToolResult.skipped("知识库检索需要非空 query，本次未发起检索。");
        }

        var evidence = context.state().getEvidence();
        StopReason denied = evidence.admit(query, arguments.path("gap").isTextual() ? arguments.path("gap").textValue() : "");
        if (denied != null) {
            return AgentToolResult.skipped(switch (denied) {
                case REPEATED_QUERY -> "已查过相同问题，不会重复检索。";
                case MISSING_GAP -> "补查未指出新的具体资料缺口。";
                default -> "本轮知识库检索已停止。";
            } + "请用已有片段作答，说明仍缺的依据；需要其他来源时使用对应工具。");
        }
        int before = evidence.size();
        try {
            KnowledgeBaseResult result = knowledgeBaseService.retrieve(context.turnId(), query, evidence);
            int fresh = evidence.size() - before;
            if (result.found()) {
                context.state().setFromKnowledgeBase(true);
                context.state().setKnowledgeStatus("HIT");
                context.state().setKnowledgeFragments(evidence.size());
                context.state().setKnowledgeBaseContent(evidence.preview());
            } else if (!Boolean.TRUE.equals(context.state().getFromKnowledgeBase()) && !"FAILED".equals(context.state().getKnowledgeStatus())) {
                context.state().setFromKnowledgeBase(false);
                context.state().setKnowledgeStatus("MISS");
            }

            ObjectNode response = objectMapper.createObjectNode();
            response.put("found", result.found());
            response.put("newFragments", fresh);
            response.put("context", result.context());
            ArrayNode sources = response.putArray("sources");
            result.sources().forEach(source -> {
                ObjectNode item = sources.addObject();
                item.put("document", source.documentName());
                // The bounded context already contains excerpt text; do not inject it a second time.
                item.put("score", source.score());
            });

            return AgentToolResult.success(
                    objectMapper.writeValueAsString(response),
                    result.found()
                            ? "可用 " + result.sources().size() + " 个片段，新增 " + fresh + " 个"
                            : "未命中，新增 0 个片段",
                    evidence.closedReason() == null ? "证据足够即可回答；确有缺口才补查。"
                            : "本轮知识库已停止检索；使用已有证据，说明剩余缺口。"
            );
        } catch (Exception exception) {
            evidence.close(StopReason.KNOWLEDGE_FAILED);
            context.state().setKnowledgeBaseError(exception.getMessage());
            if (!Boolean.TRUE.equals(context.state().getFromKnowledgeBase())) {
                context.state().setFromKnowledgeBase(false);
                context.state().setKnowledgeStatus("FAILED");
            }
            return AgentToolResult.failure(
                    "知识库检索失败：" + exception.getMessage(),
                    "知识库检索失败",
                    exception.getMessage()
            );
        }
    }
}
