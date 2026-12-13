package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.tool.KnowledgeBaseSearchTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class KnowledgeEvidenceTest {
    private KnowledgeBaseResult.Source source(String text, double score) {
        return new KnowledgeBaseResult.Source("资料", text, score);
    }

    @Test void onlyTheFirstSearchCanOmitTheGapAndSkippedQueriesAreNeverCounted() {
        var e = new KnowledgeEvidence();
        assertThat(e.admit("window function",null)).isNull();
        assertThat(e.admit("second form","   ")).isEqualTo(StopReason.MISSING_GAP);
        assertThat(e.searches()).isOne();
        var e2 = new KnowledgeEvidence();
        e2.admit(" Window  FUNCTION ",null);
        assertThat(e2.admit("window\tfunction", "other gap")).isEqualTo(StopReason.REPEATED_QUERY);
        assertThat(e2.searches()).isOne();
        var e3 = new KnowledgeEvidence();
        e3.admit("one",null); e3.admit("two","Missing refund rule");
        assertThat(e3.admit("three","missing   REFUND rule")).isEqualTo(StopReason.MISSING_GAP);
        assertThat(e3.searches()).isEqualTo(2);
    }

    @Test void afterAnInitialMissOneTargetedReformulationIsPossibleButNoProgressClosesTheTool() {
        var e = new KnowledgeEvidence(); e.admit("first",null);
        assertThat(e.merge(List.of(),3)).isZero(); assertThat(e.closedReason()).isNull();
        assertThat(e.admit("second","missing definition")).isNull();
        assertThat(e.merge(List.of(),3)).isZero(); assertThat(e.closedReason()).isEqualTo(StopReason.NO_NEW_EVIDENCE);
        assertThat(e.admit("third","another gap")).isEqualTo(StopReason.NO_NEW_EVIDENCE);
    }

    @Test void distinctPassagesAndSafetyCapArePerTurnAndEarlyAndLateEvidenceFitInTheBudget() {
        var e = new KnowledgeEvidence(); e.admit("first",null);
        assertThat(e.merge(List.of(source("early " + "甲".repeat(900),.9),source("less relevant",.1)),3)).isEqualTo(2);
        e.admit("second","refunds");
        assertThat(e.merge(List.of(source("less   relevant",.99),source("late " + "乙".repeat(900),.8)),3)).isOne();
        e.admit("third","activation");
        assertThat(e.merge(List.of(source("third excerpt",1.0)),3)).isOne();
        assertThat(e.size()).isEqualTo(4); assertThat(e.closedReason()).isEqualTo(StopReason.KNOWLEDGE_LIMIT);
        var estimator = new AgentTokenEstimator(new AgentContextProperties());
        var text = e.forModel(estimator,210);
        assertThat(text).contains("early", "late", "third excerpt"); assertThat(estimator.estimateText(text)).isLessThanOrEqualTo(210);
        assertThat(new KnowledgeEvidence().size()).isZero();
    }

    @Test void aTargetedRepeatCanResurfaceAPreviouslyCutExcerptWithoutClaimingNewEvidence() {
        var e = new KnowledgeEvidence(); e.admit("first",null);
        e.merge(List.of(source("first",6),source("2",5),source("3",4),source("4",3),source("5",2),source("low ranked fact",1)),3);
        assertThat(e.preview()).doesNotContain("low ranked fact");
        e.admit("detail","which exception applies?");
        assertThat(e.merge(List.of(source("low ranked fact",10)),3)).isZero();
        assertThat(e.closedReason()).isEqualTo(StopReason.NO_NEW_EVIDENCE);
        assertThat(e.preview()).contains("first", "low ranked fact");
    }

    @Test void changingOnlyTheCorpusBriefChangesTheModelToolDescription() {
        var mapper = new ObjectMapper(); var service = mock(KnowledgeBaseService.class);
        var generic = new KnowledgeBaseSearchTool(service,mapper,"   ");
        var finance = new KnowledgeBaseSearchTool(service,mapper,"业务字典：\n  提供退款与客户收入指标口径。");
        assertThat(generic.description()).doesNotContain("教材").contains("管理员配置");
        assertThat(finance.description()).contains("业务字典： 提供退款与客户收入指标口径。").doesNotContain("教材");
        assertThat(finance.parameters(mapper).path("properties").has("gap")).isTrue();
        assertThat(finance.parameters(mapper).path("required").toString()).isEqualTo("[\"query\"]");
    }
}
