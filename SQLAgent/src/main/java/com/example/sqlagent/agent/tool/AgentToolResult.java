package com.example.sqlagent.agent.tool;

import com.example.sqlagent.agent.DatabaseEvidence.View;
import java.sql.*;

/** Result and audit payload; a local replay is successful but is not another database execution. */
public record AgentToolResult(String content, String summary, String detail, boolean success,
                              boolean consumedBudget, View evidenceView, boolean retryable) {
    public String stepStatus() {
        if (evidenceView != null && success && !consumedBudget) return "reused";
        return !consumedBudget ? "skipped" : success ? "completed" : "failed";
    }

    public static AgentToolResult success(String content, String summary, String detail) {
        return new AgentToolResult(content, summary, detail, true, true, null, false);
    }

    public static AgentToolResult reused(View view, String reference, String detail) {
        return new AgentToolResult(reference, "已复用本轮数据库证据", detail, true, false, view, false);
    }

    public static AgentToolResult skipped(String explanation) { return skipped("未发出工具请求", explanation); }
    public static AgentToolResult skipped(String summary, String detail) {
        return new AgentToolResult(detail, summary, detail, false, false, null, false);
    }

    public static AgentToolResult failure(String content, String summary, String detail) {
        return new AgentToolResult(content, summary, detail, false, true, null, false);
    }

    /** Retry only known transient JDBC failures, never syntax/authorization/read-only rejections. */
    public static AgentToolResult databaseFailure(String content, String summary, Exception error) {
        boolean transientFailure = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                String state = sql.getSQLState();
                if (state != null && (state.startsWith("28") || state.startsWith("42"))) break;
                if (sql instanceof SQLTransientException || sql instanceof SQLRecoverableException ||
                        (state != null && (state.startsWith("08") || state.startsWith("40") || state.equals("HYT00")))) {
                    transientFailure = true;
                    break;
                }
            }
        }
        return new AgentToolResult(content, summary, error.getMessage(), false, true, null, transientFailure);
    }
}
