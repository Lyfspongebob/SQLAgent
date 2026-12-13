package com.example.sqlagent.agent.tool;

/**
 * 工具执行时可见的租户边界。
 *
 * <p>每个工具都必须用 userId/sessionId 做数据归属校验；
 * state 只收集本轮结构化结果，不作为跨轮上下文存储。</p>
 */
public record AgentToolContext(
        long userId,
        Long sessionId,
        long turnId,
        Long dataSourceConfigId,
        AgentExecutionState state
) {
}
