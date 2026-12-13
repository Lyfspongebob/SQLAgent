package com.example.sqlagent.agent;

/** Content-free, stable codes for the ledger; retrieval stops do not disable other tools. */
public enum StopReason {
    MODEL_ANSWER, EVIDENCE_ACCEPTED, NO_MATCH, NO_NEW_EVIDENCE, REPEATED_QUERY, MISSING_GAP,
    KNOWLEDGE_LIMIT, KNOWLEDGE_FAILED, TOOL_BUDGET, STEP_BUDGET, REPEATED_TOOL, DATABASE_NO_PROGRESS, CONTEXT_BUDGET, MODEL_ERROR, EMPTY_ANSWER
}
