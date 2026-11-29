package com.example.sqlagent.agent.tool;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AgentToolRegistry {
    private final Map<String, AgentTool> tools;

    public AgentToolRegistry(List<AgentTool> agentTools) {
        Map<String, AgentTool> registered = new LinkedHashMap<>();
        for (AgentTool tool : agentTools) {
            AgentTool previous = registered.put(tool.name(), tool);
            if (previous != null) {
                throw new IllegalStateException(
                        "Agent 工具名称重复: " + tool.name()
                );
            }
        }
        this.tools = Collections.unmodifiableMap(registered);
    }

    public List<AgentTool> all() {
        return List.copyOf(tools.values());
    }
}
