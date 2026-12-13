package com.example.sqlagent.agent.tool;

import com.example.sqlagent.agent.DatabaseSchemaService;
import com.example.sqlagent.datasource.DataSourceConfig;
import com.example.sqlagent.datasource.DataSourceConfigRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * 读取真实数据库 schema，支持按表过滤。
 *
 * <p>该工具避免模型根据历史对话猜测字段，并在每次调用时校验数据源属于当前用户。</p>
 */
@Component
public class DatabaseSchemaTool implements AgentTool {
    private final DataSourceConfigRepository configRepository;
    private final DatabaseSchemaService schemaService;

    public DatabaseSchemaTool(
            DataSourceConfigRepository configRepository,
            DatabaseSchemaService schemaService
    ) {
        this.configRepository = configRepository;
        this.schemaService = schemaService;
    }

    @Override
    public String name() {
        return "inspect_database_schema";
    }

    @Override
    public String description() {
        return "读取当前用户所选数据源的真实表、字段和类型。"
                + "可以传 table_name 只查看一张表，也可以不传查看全部表；相同范围默认复用本轮快照。";
    }

    @Override
    public ObjectNode parameters(ObjectMapper mapper) {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode tableName = properties.putObject("table_name");
        tableName.put("type", "string");
        tableName.put("description", "可选，表名或视图名；不传则读取全部");
        properties.putObject("refresh").put("type", "boolean").put("description", "仅在确需更新快照时设为 true；同一范围最多刷新一次");
        schema.putArray("required");
        return schema;
    }

    @Override
    public AgentToolResult execute(
            AgentToolContext context,
            JsonNode arguments
    ) {
        if (context.dataSourceConfigId() == null) {
            return AgentToolResult.failure(
                    "{\"error\":\"没有选择数据源\"}",
                    "无法读取数据库结构",
                    "SQL Agent 模式需要先选择数据源"
            );
        }

        DataSourceConfig config = configRepository
                .findByIdAndUserId(
                        context.dataSourceConfigId(),
                        context.userId()
                )
                .orElse(null);
        if (config == null) {
            return AgentToolResult.failure(
                    "{\"error\":\"数据源不存在或无权使用\"}",
                    "读取数据库结构失败",
                    "数据源不属于当前用户"
            );
        }

        String tableName = arguments.path("table_name").asText(null);
        try {
            String schema = schemaService.describeSchema(config, tableName);
            String summary = tableName == null || tableName.isBlank()
                    ? "读取数据库结构"
                    : "读取表 " + tableName + " 的结构";
            return AgentToolResult.success(
                    schema,
                    summary,
                    "数据源：" + config.getName()
                            + "；返回 " + schema.length() + " 字符"
            );
        } catch (Exception exception) {
            return AgentToolResult.databaseFailure(
                    "读取数据库结构失败：" + exception.getMessage(),
                    "读取数据库结构失败",
                    exception
            );
        }
    }
}
