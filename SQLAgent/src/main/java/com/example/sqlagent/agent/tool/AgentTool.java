package com.example.sqlagent.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Agent 可调用工具的统一协议。
 *
 * <p>name 必须全局唯一；parameters 必须返回 JSON Schema；execute 不应直接抛出
 * 可预期业务错误，而应返回 success=false 的 AgentToolResult，让模型根据观察自行修正。</p>
 */
public interface AgentTool {
    String name();

    String description();

    ObjectNode parameters(ObjectMapper objectMapper);

    AgentToolResult execute(AgentToolContext context, JsonNode arguments);
}
