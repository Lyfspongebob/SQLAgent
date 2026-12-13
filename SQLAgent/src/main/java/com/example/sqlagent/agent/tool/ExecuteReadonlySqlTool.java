package com.example.sqlagent.agent.tool;

import com.example.sqlagent.agent.SqlSafetyService;
import com.example.sqlagent.datasource.DataSourceConfig;
import com.example.sqlagent.datasource.DataSourceConfigRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 受控数据库执行工具。
 *
 * <p>安全检查分两层：模型应先调用 ValidateSqlTool 判断类型；
 * 真正执行时 SqlSafetyService 仍会重新解析并拒绝非单条 SELECT。
 * 模型给出的 SQL 永远不能直接绕过这一层执行。</p>
 */
@Component
public class ExecuteReadonlySqlTool implements AgentTool {
    private final DataSourceConfigRepository configRepository;
    private final SqlSafetyService safetyService;
    private final ObjectMapper objectMapper;

    @Value("${agent.max-tool-result-rows:50}")
    private int maxToolResultRows = 50;

    public ExecuteReadonlySqlTool(
            DataSourceConfigRepository configRepository,
            SqlSafetyService safetyService,
            ObjectMapper objectMapper
    ) {
        this.configRepository = configRepository;
        this.safetyService = safetyService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "execute_readonly_sql";
    }

    @Override
    public String description() {
        return "在用户数据源上执行单条只读 SELECT；相同 SQL 默认复用本轮快照。"
                + "只能执行 SELECT；INSERT/UPDATE/DELETE/DDL 永远会被拒绝。";
    }

    @Override
    public ObjectNode parameters(ObjectMapper mapper) {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode sql = properties.putObject("sql");
        sql.put("type", "string");
        sql.put("description", "单条只读 SELECT SQL");
        properties.putObject("refresh").put("type", "boolean").put("description", "仅在确需最新数据时设为 true；相同 SQL 最多刷新一次");
        schema.putArray("required").add("sql");
        return schema;
    }

    @Override
    public AgentToolResult execute(
            AgentToolContext context,
            JsonNode arguments
    ) {
        String sql = arguments.path("sql").asText("");
        context.state().setSqlGenerated(sql);
        context.state().setSqlResults(null);
        context.state().setSqlExecutionSuccess(false);
        context.state().setSqlErrorMessage(null);
        // 数据源归属由当前用户和本轮数据源 ID 共同决定，防止模型传入他人数据源。
        if (context.dataSourceConfigId() == null) {
            context.state().setSqlErrorMessage("没有选择数据源");
            return AgentToolResult.failure(
                    "{\"error\":\"没有选择数据源\"}",
                    "无法执行 SQL",
                    "当前消息没有数据源上下文"
            );
        }

        DataSourceConfig config = configRepository
                .findByIdAndUserId(
                        context.dataSourceConfigId(),
                        context.userId()
                )
                .orElse(null);
        if (config == null) {
            context.state().setSqlErrorMessage("数据源不存在或无权使用");
            return AgentToolResult.failure(
                    "{\"error\":\"数据源不存在或无权使用\"}",
                    "SQL 执行失败",
                    "数据源不属于当前用户"
            );
        }

        try {
            SqlSafetyService.ExecutionResult execution =
                    safetyService.executeReadOnly(config, sql);
            ObjectNode result = objectMapper.createObjectNode();
            result.put("sql", execution.sql());
            result.put("source_truncated", execution.truncated());
            result.set("columns", objectMapper.valueToTree(execution.columns()));
            result.put("elapsed_ms", execution.elapsedMs());
            result.put("rows_fetched", execution.rows().size());
            // Store the rows already fetched (bounded by max-query-rows); the prompt has a separate limit.
            result.put("rows_captured", execution.rows().size());
            result.put("model_row_limit", Math.max(1, maxToolResultRows));
            result.put("cells_abbreviated", execution.cellsAbbreviated());
            result.set("rows", objectMapper.valueToTree(execution.rows()));

            context.state().setSqlGenerated(execution.sql());
            context.state().setSqlResults(execution.rows());
            context.state().setSqlExecutionSuccess(true);
            if ("QUERY_EXECUTION_FAILED".equals(context.state().getErrorCode())) context.state().setErrorCode(null);
            context.state().setSqlErrorMessage(null);

            return AgentToolResult.success(
                    objectMapper.writeValueAsString(result),
                    "只读查询执行成功",
                    "返回 " + execution.rows().size() + " 行"
                            + (execution.truncated() ? "，结果已截断" : "")
            );
        } catch (Exception exception) {
            context.state().setSqlExecutionSuccess(false);
            context.state().setSqlErrorMessage(exception.getMessage());
            context.state().setErrorCode("QUERY_EXECUTION_FAILED");
            return AgentToolResult.databaseFailure(
                    "SQL 执行被拒绝或失败：" + exception.getMessage(),
                    "只读查询未成功",
                    exception
            );
        }
    }
}
