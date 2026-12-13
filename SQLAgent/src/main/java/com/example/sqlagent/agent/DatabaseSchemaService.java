package com.example.sqlagent.agent;

import com.example.sqlagent.datasource.DataSourceConfig;
import com.example.sqlagent.datasource.DynamicDataSourceManager;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.QueryExecutionException;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.sql.*;

@Service
public class DatabaseSchemaService {
    private final DynamicDataSourceManager dataSourceManager;

    @Value("${agent.max-schema-chars:30000}")
    private int maxSchemaChars = 30_000;

    public DatabaseSchemaService(DynamicDataSourceManager dataSourceManager) {
        this.dataSourceManager = dataSourceManager;
    }

    /** Bound acquisition at whole metadata records, never halfway through an identifier or type. */
    public String describeSchema(DataSourceConfig config, String tableName) {
        int limit = Math.max(2_000, Math.min(maxSchemaChars, 100_000));
        ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("database", config.getDatabaseName()).put("db_type", config.getDbType());
        result.put("scope_table", tableName == null || tableName.isBlank() ? null : tableName);
        result.put("source_truncated", false);
        var tables = result.putArray("tables");
        int chars = result.toString().length();
        try (Connection c = dataSourceManager.getDataSource(config).getConnection()) {
            var meta = c.getMetaData();
            String escape = meta.getSearchStringEscape();
            String pattern = tableName == null || tableName.isBlank() ? "%" : literalPattern(tableName, escape);
            try (ResultSet ts = meta.getTables(safeCatalog(c), literalPattern(safeSchema(c), escape), pattern, new String[]{"TABLE", "VIEW"})) {
                while (ts.next()) {
                    String name = ts.getString("TABLE_NAME");
                    var table = JsonNodeFactory.instance.objectNode().put("name", name).put("type", ts.getString("TABLE_TYPE"));
                    String catalog = ts.getString("TABLE_CAT"), schema = ts.getString("TABLE_SCHEM");
                    if (catalog != null) table.put("catalog", catalog);
                    if (schema != null) table.put("schema", schema);
                    table.put("columns_truncated", false);
                    var columns = table.putArray("columns");
                    int cost = table.toString().length() + 1;
                    if (chars + cost > limit) { result.put("source_truncated", true); break; }
                    tables.add(table);
                    chars += cost;
                    try (ResultSet cs = meta.getColumns(catalog, literalPattern(schema, escape), literalPattern(name, escape), "%")) {
                        while (cs.next()) {
                            if (!name.equals(cs.getString("TABLE_NAME"))) continue;
                            var column = JsonNodeFactory.instance.objectNode().put("name", cs.getString("COLUMN_NAME"))
                                    .put("type", cs.getString("TYPE_NAME")).put("size", cs.getInt("COLUMN_SIZE"));
                            int nullable = cs.getInt("NULLABLE");
                            if (nullable == DatabaseMetaData.columnNullableUnknown) column.putNull("nullable");
                            else column.put("nullable", nullable == DatabaseMetaData.columnNullable);
                            cost = column.toString().length() + 1;
                            if (chars + cost > limit) {
                                result.put("source_truncated", true);
                                table.put("columns_truncated", true);
                                break;
                            }
                            columns.add(column);
                            chars += cost;
                        }
                    }
                    if (result.get("source_truncated").booleanValue()) break;
                }
            }
            return result.toString();
        } catch (SQLException e) {
            throw new QueryExecutionException(ErrorCode.QUERY_EXECUTION_FAILED, "读取数据库结构失败：" + e.getMessage(), e);
        }
    }

    private static String literalPattern(String name, String escape) {
        if (name == null || escape == null || escape.isEmpty()) return name;
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    private String safeCatalog(Connection c) {
        try { return c.getCatalog(); } catch (SQLException ignored) { return null; }
    }
    private String safeSchema(Connection c) {
        try { return c.getSchema(); } catch (SQLException ignored) { return null; }
    }
}
