package com.example.sqlagent.agent;

/** REQUIRED applies only to the submitted turn; OFF can also be stored as a session preference. */
public enum KnowledgeMode {
    AUTO, REQUIRED, OFF;

    public static KnowledgeMode resolve(boolean sessionDisabled, KnowledgeMode requested, Boolean legacyEnabled) {
        if (sessionDisabled) return OFF;
        if (requested != null) return requested;
        return Boolean.FALSE.equals(legacyEnabled) ? OFF : AUTO;
    }
}
