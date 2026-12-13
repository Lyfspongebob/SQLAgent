package com.example.sqlagent.agent.tool;

import com.example.sqlagent.agent.DatabaseEvidence;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

@Component
public class ReadDatabaseEvidenceTool implements AgentTool {
    public String name() { return DatabaseEvidence.READ; }
    public String description() { return "从本轮数据库原始观察按表、列或行回读被省略的细节，不重连数据库、不执行 SQL。"; }
    public ObjectNode parameters(ObjectMapper mapper) {
        var schema = mapper.createObjectNode().put("type", "object").put("additionalProperties", false);
        var p = schema.putObject("properties");
        p.putObject("observation_id").put("type", "integer").put("description", "本轮证据的 source_observation_id");
        p.putObject("table_name").put("type", "string").put("description", "结构快照中的准确表名；指定时按字段分页，否则按表分页");
        p.putObject("column").put("type", "string").put("description", "SQL 快照中要单独看的结果列");
        p.putObject("offset").put("type", "integer").put("minimum", 0).put("description", "从 0 开始的行、表或字段位置");
        p.putObject("limit").put("type", "integer").put("minimum", 1).put("maximum", 50).put("description", "默认 10");
        schema.putArray("required").add("observation_id");
        return schema;
    }
    public AgentToolResult execute(AgentToolContext ctx, JsonNode args) {
        var evidence = ctx.state().getDatabaseEvidence();
        return evidence == null ? AgentToolResult.skipped("本轮没有数据库证据") : evidence.read(ctx, args);
    }
}
