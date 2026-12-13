package com.example.sqlagent.agent.tool;

import lombok.Data;
import com.example.sqlagent.agent.KnowledgeEvidence;
import com.example.sqlagent.agent.DatabaseEvidence;

import java.util.List;
import java.util.Map;

/**
 * 单个 Agent Run 内部共享的结构化工具结果。
 *
 * <p>工具通过它把 SQL、查询行、知识库状态传回 AgentRuntime；它不是跨轮记忆，
 * 跨轮需要的信息会由 AgentExecutionPersistence 汇总到 workingMemory。</p>
 */
@Data
public class AgentExecutionState {
    private final KnowledgeEvidence evidence = new KnowledgeEvidence();
    private DatabaseEvidence databaseEvidence;
    private String sqlGenerated;
    private List<Map<String, Object>> sqlResults;
    private Boolean sqlExecutionSuccess;
    private String sqlErrorMessage;
    private String errorCode;
    private Boolean fromKnowledgeBase;
    private String knowledgeStatus;
    private int knowledgeFragments;
    private String knowledgeBaseContent;
    private String knowledgeBaseError;
}
