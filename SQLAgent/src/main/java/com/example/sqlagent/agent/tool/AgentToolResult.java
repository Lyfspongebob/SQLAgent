package com.example.sqlagent.agent.tool;

/**
 * 工具观察的双层表示。
 *
 * <p>content 保存完整机器可读结果并持久化；summary/detail 面向工作流和后续上下文压缩。
 * 失败也是正常观察，不是运行时异常。</p>
 */
public record AgentToolResult(
        String content,
        String summary,
        String detail,
        boolean success
) {
    public static AgentToolResult success(
            String content,
            String summary,
            String detail
    ) {
        return new AgentToolResult(content, summary, detail, true);
    }

    public static AgentToolResult failure(
            String content,
            String summary,
            String detail
    ) {
        return new AgentToolResult(content, summary, detail, false);
    }
}
