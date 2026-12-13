package com.example.sqlagent.analytics;

import com.example.sqlagent.chat.*;
import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.datasource.*;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:dashboard_flow;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "agent.context.max-recent-messages=1", "deepseek.model=deepseek-v4-flash",
        "admin.registration-key=test-admin-registration-key", "agent.max-steps=8", "agent.max-tool-calls=6",
        "zhipu.max-searches-per-turn=3", "zhipu.knowledge-base-description=收录数据库课程教材与业务指标字典，可查 MySQL 查询及客户指标口径。"})
class DashboardFlowTest {
    static final Instant EPOCH = Instant.parse("2026-12-01T06:00:00Z");
    static final String MODEL = "http://localhost/mock-deepseek", KB = "http://localhost/mock-retrieval";
    static final String DASH = "/admin/analytics";
    static final String PRIVATE = "PRIVATE_MESSAGE_MUST_NOT_APPEAR";
    @TestConfiguration static class Config {
        @Bean @Primary MutableClock testTime() { return new MutableClock(); }
    }
    static class MutableClock extends Clock {
        volatile Instant time = EPOCH;
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(time, zone); }
        public Instant instant() { return time; }
    }
    @LocalServerPort int port;
    @Autowired RestTemplate rest;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired JdbcTemplate db;
    @Autowired UsageLedger ledger;
    @Autowired DashboardQueries queries;
    @Autowired ChatSessionService sessions;
    @Autowired ChatSessionRepository sessionRepository;
    @Autowired ChatMessageRepository messageRepository;
    @Autowired DataSourceConfigRepository configs;
    @Autowired AgentContextProperties contextProperties;
    @MockitoBean DynamicDataSourceManager dynamic;
    final HttpClient http = HttpClient.newHttpClient();
    MockRestServiceServer server;

    @BeforeEach void setup() { clock.time = EPOCH; server = MockRestServiceServer.bindTo(rest).build(); }
    @AfterEach void verifyProviderRequests() { server.verify(); }
    record Login(long uid, String token, String username) {}

    @Test void guardsEveryEndpointAndListsAccountsWithNoActivity() throws Exception {
        Login admin = login(true), user = login(false);
        long sid = session(user);
        for (String path : List.of("/overview", "/users", "/users/1/sessions", "/users/1/sessions/2/turns", "/users/1/sessions/2/turns/3/calls")) {
            request(null,"GET",DASH + path,null,401);
            request(user,"GET",DASH + path,null,403);
            request(admin,"GET",DASH + path,null,200);
        }
        JsonNode row = get(admin, DASH + "/users?q=" + user.username).path("items").get(0);
        assertThat(row.path("item").path("role").asText()).isEqualTo("USER");
        assertThat(row.path("tracked").path("turns").asLong()).isZero();
        JsonNode sess = get(admin, DASH + "/users/" + user.uid + "/sessions?q=" + sid).path("items").get(0);
        assertThat(sess.path("item").path("existingSession").asBoolean()).isFalse();
        assertThat(sess.path("period").path("turns").asLong()).isZero();
        request(admin,"GET",DASH + "/users?size=51",null,400);
        request(admin,"GET",DASH + "/overview?days=2",null,400);
        request(admin,"PUT","/chat/session/"+sid+"/knowledge",Map.of("disabled",true),403);
        request(user,"POST","/chat/send",Map.of("message","  ","sessionId",sid),400);
        assertThat(queries.turns(user.uid,sid,0,1,10,"").total()).isZero();
        assertThat(get(admin,DASH + "/overview").path("trend").get(0).path("stats").isNull()).isTrue();
    }

    @Test void forcedSearchRunsBeforeFirstDecisionAndSummaryBelongsToNextTurnEvenAfterDeletion() throws Exception {
        Login admin = login(true);
        long sid = session(admin);
        // Two raw hits, one usable (deduplicated) fragment. Mock server enforces request order.
        server.expect(requestTo(KB)).andExpect(jsonPath("$.query").value(PRIVATE)).andRespond(withSuccess("""
                {"code":200,"data":[{"text":"private course excerpt","metadata":{"doc_name":"private_handout"}},
                                      {"text":"private course excerpt"}]}
                """, MediaType.APPLICATION_JSON));
        model().andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andExpect(req -> assertThat(((MockClientHttpRequest) req).getBodyAsString()).contains("private course excerpt", "tool_call_id"))
                .andRespond(ok(reply("forced",nums(13),Map.of("content","answer"))));
        JsonNode first = send(admin,sid,"REQUIRED");
        assertThat(first.path("knowledgeStatus").asText()).isEqualTo("HIT");
        assertThat(first.path("knowledgeFragments").asInt()).isOne();
        model().andExpect(jsonPath("$.tools").doesNotExist()).andExpect(jsonPath("$.thinking").doesNotExist()).andRespond(ok(reply("summary",nums(5), Map.of("content","summary"))));
        model().andRespond(ok(reply("zero",nums(0),Map.of("content","ok"))));
        assertThat(send(admin,sid,null).path("knowledgeStatus").asText()).isEqualTo("NOT_USED");
        JsonNode history = get(admin,"/chat/history/"+sid);
        assertThat(history.get(1).path("knowledgeFragments").asInt()).isOne();
        assertThat(history.get(3).path("knowledgeStatus").asText()).isEqualTo("NOT_USED");
        var rows = queries.turns(admin.uid,sid,0,1,10,"").items();
        assertThat(rows).hasSize(2);
        var secondCalls = queries.calls(admin.uid,sid,rows.get(0).item().id(),1,10).items();
        assertThat(secondCalls).extracting(DashboardData.Call::purpose).containsExactlyInAnyOrder("SUMMARY","FINAL_ANSWER");
        assertThat(secondCalls).extracting(DashboardData.Call::totalTokens).containsExactlyInAnyOrder(0L,5L);
        assertThat(rows.get(0).period().unknownCalls()).isZero();
        String root = DASH + "/users/" + admin.uid + "/sessions";
        long tid = rows.get(1).item().id();
        JsonNode calls = get(admin, root + "/" + sid + "/turns/" + tid + "/calls");
        assertThat(calls.toString()).doesNotContain(PRIVATE,"private course excerpt","private_handout","test-key");
        var firstCalls = queries.calls(admin.uid,sid,tid,1,10).items();
        var retrieval = firstCalls.stream().filter(c -> c.provider().equals("ZHIPU")).findFirst().orElseThrow();
        assertThat(retrieval.requestId()).isNotBlank(); assertThat(retrieval.elapsedMs()).isNotNegative();
        assertThat(retrieval.fragmentCount()).isEqualTo(2); assertThat(retrieval.usableFragments()).isEqualTo(1);
        assertThat(retrieval.totalTokens()).isNull(); assertThat(retrieval.newFragments()).isOne();
        assertThat(calls.path("turn").path("kbStopReason").asText()).isEqualTo("EVIDENCE_ACCEPTED");
        assertThat(calls.path("turn").path("stopReason").asText()).isEqualTo("MODEL_ANSWER");
        request(admin,"DELETE","/chat/session/"+sid,null,200);
        assertThat(sessionRepository.existsById(sid)).isFalse();
        var row = queries.sessions(admin.uid,7,1,10,"").items().get(0);
        assertThat(row.item().deletedAt()).isNotNull();
        assertThat(row.period().tokens()).isEqualTo(18); assertThat(row.period().turns()).isEqualTo(2);
        assertThat(queries.calls(admin.uid,sid,tid,1,10).total()).isEqualTo(2);
        assertThat(get(admin,DASH+"/users?q="+admin.username).path("items").get(0).path("tracked").path("tokens").asLong()).isEqualTo(18);
    }

    @Test void autoUsesToolOnDemandAndClosedSessionRejectsEvenAnInventedToolCall() throws Exception {
        Login user = login(false);
        long sid = session(user);
        model().andExpect(jsonPath("$.thinking").doesNotExist()).andRespond(ok(reply("auto-1",nums(10),toolCall())));
        server.expect(requestTo(KB)).andRespond(ok("{\"code\":200,\"data\":[]}"));
        model().andRespond(ok(reply("auto-2",null,Map.of("content","done"))));
        assertThat(send(user,sid,"AUTO").path("knowledgeStatus").asText()).isEqualTo("MISS");
        var s = queries.sessions(user.uid,7,1,10,"").items().get(0).period();
        assertThat(s.modelCalls()).isEqualTo(2); assertThat(s.turns()).isOne(); assertThat(s.tokens()).isEqualTo(10);
        assertThat(s.unknownCalls()).isOne(); assertThat(s.misses()).isOne();
        long off = session(user);
        request(user,"PUT","/chat/session/"+off+"/knowledge",Map.of("disabled",true),200);
        assertThat(get(user,"/chat/sessions").findValues("knowledgeBaseDisabled")).anyMatch(JsonNode::asBoolean);
        model().andExpect(req -> {
            String tools = json.readTree(((MockClientHttpRequest)req).getBodyAsString()).path("tools").toString();
            assertThat(tools).doesNotContain("search_knowledge_base").contains("validate_sql","search_session_documents");
        }).andRespond(ok(reply("off-1",nums(4),toolCall())));
        model().andRespond(ok(reply("off-2",nums(5),Map.of("content","done"))));
        assertThat(send(user,off,"REQUIRED").path("knowledgeStatus").asText()).isEqualTo("OFF");
        var offTurn = queries.turns(user.uid,off,0,1,10,"").items().get(0);
        assertThat(offTurn.item().knowledgeMode()).isEqualTo("OFF"); assertThat(offTurn.period().searches()).isZero();
        long failed = session(user);
        server.expect(requestTo(KB)).andRespond(ok("{\"code\":401,\"message\":\"bad key\"}"));
        model().andRespond(ok(reply("forced-failed", nums(4),Map.of("content","一般解释"))));
        JsonNode answer = send(user,failed,"REQUIRED");
        assertThat(answer.path("reply").asText()).startsWith("本次知识库检索失败");
        assertThat(answer.path("knowledgeStatus").asText()).isEqualTo("FAILED");
        var failedTurn = queries.turns(user.uid,failed,0,1,10,"").items().get(0);
        assertThat(failedTurn.period().failedSearches()).isOne();
        assertThat(failedTurn.item().kbStopReason()).isEqualTo("KNOWLEDGE_FAILED");
        assertThat(queries.calls(user.uid,failed,failedTurn.item().id(),1,10).items()).filteredOn(c -> "ZHIPU".equals(c.provider()))
                .singleElement().satisfies(c -> assertThat(c.newFragments()).isNull());
    }

    @Test void receiptsSurviveErrorsAreDeduplicatedAndMissingIsNotZero() throws Exception {
        Login user = login(false);
        long sid = session(user);
        // Same provider ID in two actual responses: keep both attempts, count only the canonical receipt.
        model().andRespond(ok(reply("repeat-id",nums(8),toolCall())));
        server.expect(requestTo(KB)).andRespond(ok("{\"code\":200,\"data\":[]}"));
        model().andRespond(ok(reply("repeat-id",nums(8),Map.of("content","done"))));
        send(user,sid,null);
        var turn = queries.turns(user.uid,sid,0,1,10,"").items().get(0);
        assertThat(turn.period().modelCalls()).isEqualTo(2); assertThat(turn.period().tokens()).isEqualTo(8);
        assertThat(turn.period().promptTokens()).isEqualTo(8L); assertThat(turn.period().completionTokens()).isZero();
        assertThat(turn.period().promptReceipts()).isOne();
        assertThat(turn.period().duplicateCalls()).isOne(); assertThat(turn.period().unknownCalls()).isZero();
        long invalid = session(user);
        // Parsed receipt precedes validation of model content; also preserve usage on an HTTP error.
        model().andRespond(ok("{\"id\":\"invalid-result\",\"usage\":{\"total_tokens\":3}}"));
        failedSend(user,invalid);
        long httpError = session(user);
        model().andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\":\"http-fail\",\"usage\":{\"prompt_tokens\":4,\"total_tokens\":4}}"));
        failedSend(user,httpError);
        for (long id : new long[]{invalid,httpError}) {
            var t = queries.turns(user.uid,id,7,1,10,"").items().get(0);
            assertThat(t.item().state()).isEqualTo("FAILED"); assertThat(t.period().tokens()).isEqualTo(id == invalid ? 3 : 4);
            var c = queries.calls(user.uid,id,t.item().id(),1,10).items().get(0);
            assertThat(c.state()).isEqualTo("FAILED"); assertThat(c.completionTokens()).isNull();
            assertThat(c.purpose()).isEqualTo("DECISION"); assertThat(t.item().stopReason()).isEqualTo("MODEL_ERROR");
        }
        long missing = session(user);
        model().andRespond(ok(reply("partial", Map.of("prompt_tokens",0),Map.of("content","done"))));
        send(user,missing,null);
        var m = queries.turns(user.uid,missing,0,1,10,"").items().get(0);
        assertThat(m.period().unknownCalls()).isOne(); assertThat(m.period().confirmedCalls()).isZero();
        var partial = queries.calls(user.uid,missing,m.item().id(),1,10).items().get(0);
        assertThat(partial.promptTokens()).isZero(); assertThat(partial.totalTokens()).isNull();
    }

    @Test void sseWorkerAttributesTheAcceptedTurnAndFailedSummaryDoesNotMaskTheMainReceipt() throws Exception {
        Login admin = login(true);
        long sid = session(admin);
        server.expect(requestTo(KB)).andRespond(ok("{\"code\":200,\"data\":[]}"));
        model().andRespond(ok(reply("sse-model", nums(2),Map.of("content","done"))));
        var stream = HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/chat/send/stream"))
                .timeout(Duration.ofSeconds(20)).header("satoken",admin.token).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("sessionId",sid,"message",PRIVATE,
                        "knowledgeMode","REQUIRED")))).build();
        var response = http.send(stream,HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200); assertThat(response.body()).contains("event:step", "event:result", "本次知识库未找到可用片段");
        server.verify(); server.reset();
        model().andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)); // deterministic local summary fallback is not a model receipt
        model().andExpect(req -> assertThat(json.readTree(((MockClientHttpRequest)req).getBodyAsString()).path("tools").toString())
                .doesNotContain("search_knowledge_base")).andRespond(ok(reply("after-summary-error",nums(7), Map.of("content","ok"))));
        JsonNode second = request(admin,"POST","/chat/send",Map.of("message",PRIVATE,"sessionId",sid,"useKnowledgeBase",false),200);
        assertThat(second.path("knowledgeStatus").asText()).isEqualTo("OFF");
        var rows = queries.turns(admin.uid,sid,7,1,10,"").items();
        assertThat(rows.get(0).period().tokens()).isEqualTo(7); assertThat(rows.get(0).period().unknownCalls()).isOne();
        assertThat(rows.get(0).period().searches()).isZero(); assertThat(rows.get(1).period().misses()).isOne();
    }

    @Test void shanghaiMidnightPeriodVersusTrackedLegacySessionAndRetention() throws Exception {
        Login admin = login(true), user = login(false);
        ChatSession legacy = new ChatSession(); legacy.setUserId(admin.uid); legacy.setTitle(PRIVATE);
        legacy = sessionRepository.save(legacy); // Simulate an existing session with untracked conversation history.
        ChatMessage old = new ChatMessage(); old.setUserId(admin.uid); old.setSessionId(legacy.getId()); old.setRole("user"); old.setContent(PRIVATE);
        messageRepository.save(old);
        assertThat(queries.sessions(admin.uid,0,1,10,"").total()).isZero();
        long s = legacy.getId();
        clock.time = Instant.parse("2027-01-02T15:59:59Z");  // Shanghai Jan 2, 23:59:59
        model().andRespond(ok(reply("midnight-old",nums(11),Map.of("content","done"))));
        send(admin,s,null);
        clock.time = Instant.parse("2027-01-02T16:00:01Z");  // Shanghai Jan 3, 00:00:01
        model().andRespond(ok(reply("midnight-summary",nums(1),Map.of("content","summary"))));
        model().andRespond(ok(reply("midnight-second",nums(1),Map.of("content","done"))));
        send(admin,s,null);
        long s2 = session(user);
        model().andRespond(ok(reply("midnight-user",nums(2),Map.of("content","done"))));
        send(user,s2,null);
        var overview = queries.overview(7);
        assertThat(overview.todayDau()).isEqualTo(2L);
        assertThat(overview.trend().get(5).stats().activeUsers()).isOne();
        assertThat(overview.period().activeUsers()).isEqualTo(2L);
        assertThat(overview.period().turns()).isEqualTo(3L);
        assertThat(overview.period().tokens()).isEqualTo(15L);
        clock.time = Instant.parse("2027-01-10T16:00:00Z");
        var row = queries.sessions(admin.uid,7,1,10,"").items().get(0);
        assertThat(row.item().existingSession()).isTrue(); assertThat(row.period().tokens()).isZero();
        assertThat(row.tracked().turns()).isEqualTo(2L); assertThat(row.tracked().tokens()).isEqualTo(13L);
        assertThat(queries.turns(admin.uid,s,7,1,10,"").total()).isZero();
        assertThat(queries.turns(admin.uid,s,0,1,1,"").items()).hasSize(1);
        db.update("update chat_sessions set update_time=? where id=?", LocalDateTime.now().minusDays(35), s);
        assertThat(sessions.deleteExpiredSessions(LocalDateTime.now().minusDays(14),50)).isPositive();
        assertThat(sessionRepository.existsById(s)).isFalse();
        var deleted = queries.sessions(admin.uid,0,1,10,"").items().get(0);
        assertThat(deleted.item().deletedAt()).isNotNull(); assertThat(deleted.tracked().tokens()).isEqualTo(13L);
        ledger.afterSingletonsInstantiated(); // restart / second instance cannot reset the epoch
        assertThat(queries.overview(14).trackingSince()).isEqualTo(LocalDateTime.ofInstant(EPOCH,UsageLedger.ZONE));
    }

    @Test void sixActualToolsInThreeDecisionsStillReceiveFinalAnswerFromTheHttpEndpoint() throws Exception {
        Login admin = login(true); long sid = session(admin);
        expectSixValidations("six-ok-");
        String answer = reply("six-ok-final", nums(4), Map.of("content", "六条校验已完成"));
        model().andExpect(jsonPath("$.tools").doesNotExist()).andExpect(req -> {
            var body = wire(req);
            assertPaired(body, "sql-5", "sql-6");
            assertThat(body.toString()).contains("工具调用阶段已经结束").doesNotContain("reasoning_content");
        }).andRespond(req -> { // Simulate the vendor contract which rejected the original final request.
            if (!"disabled".equals(wire(req).path("thinking").path("type").asText()))
                return withBadRequest().body("missing reasoning_content in thinking mode").createResponse(req);
            return ok(answer).createResponse(req);
        });
        assertThat(send(admin,sid,"AUTO").path("reply").asText()).isEqualTo("六条校验已完成");
        var t = queries.turns(admin.uid,sid,0,1,10,"").items().get(0);
        assertThat(t.item().stopReason()).isEqualTo("TOOL_BUDGET"); assertThat(t.item().kbStopReason()).isNull();
        assertThat(t.period().searches()).isZero(); assertThat(t.period().tokens()).isEqualTo(10L);
        assertThat(queries.calls(admin.uid,sid,t.item().id(),1,10).items()).extracting(DashboardData.Call::purpose)
                .containsExactlyInAnyOrder("DECISION","DECISION","DECISION","FINAL_ANSWER");
    }

    @Test void aRealFinalStageFailureDoesNotEraseTheStopReasonOrEarlierReceipts() throws Exception {
        Login user = login(false); long sid = session(user);
        expectSixValidations("six-fail-");
        model().andExpect(jsonPath("$.tools").doesNotExist()).andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        failedSend(user,sid);
        var t = queries.turns(user.uid,sid,0,1,10,"").items().get(0);
        assertThat(t.item().state()).isEqualTo("FAILED"); assertThat(t.item().stopReason()).isEqualTo("TOOL_BUDGET");
        assertThat(t.period().tokens()).isEqualTo(6L); assertThat(t.period().unknownCalls()).isOne();
        assertThat(queries.calls(user.uid,sid,t.item().id(),1,10).items()).filteredOn(c -> "FINAL_ANSWER".equals(c.purpose()))
                .singleElement().satisfies(c -> { assertThat(c.state()).isEqualTo("FAILED"); assertThat(c.totalTokens()).isNull(); });
    }

    @Test void losingTheToolListAfterMixedCallsStillReplaysBothKnowledgeBatchesInTheFinalRequest() throws Exception {
        Login user = login(false); long sid = session(user);
        for (int i = 1; i <= 2; i++) {
            var args = i == 1 ? Map.of("query","first lookup") : Map.of("query","targeted lookup","gap","missing refund policy");
            model().andRespond(ok(reply("mix-d" + i,nums(1),Map.of("tool_calls",List.of(
                    call("kb-" + i,"search_knowledge_base",args), call("v-" + i,"validate_sql",Map.of("sql","SELECT " + i)))))));
            server.expect(requestTo(KB)).andRespond(ok(passages("Dictionary", i == 1 ? "earlier evidence" : "later evidence")));
        }
        model().andRespond(ok(reply("mix-d3",nums(2),Map.of("tool_calls",List.of(call("v-3","validate_sql",Map.of("sql","SELECT 3")),
                call("v-4","validate_sql",Map.of("sql","SELECT 4")))))));
        model().andExpect(jsonPath("$.tools").doesNotExist()).andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andExpect(req -> { var body = wire(req); assertPaired(body,"kb-2","v-3","v-4");
                    assertThat(observations(body)).contains("earlier evidence","later evidence"); })
                .andRespond(ok(reply("mix-final",nums(3),Map.of("content","已按现有资料回答"))));
        assertThat(send(user,sid,"AUTO").path("knowledgeFragments").asInt()).isEqualTo(2);
        var t = queries.turns(user.uid,sid,0,1,10,"").items().get(0);
        assertThat(t.item().kbStopReason()).isEqualTo("TOOL_BUDGET"); assertThat(t.item().stopReason()).isEqualTo("TOOL_BUDGET");
        assertThat(t.period().searches()).isEqualTo(2); assertThat(t.period().tokens()).isEqualTo(7);
    }

    private void expectSixValidations(String prefix) throws Exception {
        for (int round = 0; round < 3; round++) {
            int first = 2 * round + 1, second = first + 1;
            model().andExpect(req -> {
                var body = wire(req); assertThat(body.path("tools").toString()).contains("validate_sql");
                if (first == 1) assertThat(body.has("thinking")).isFalse();
                else {
                    assertThat(body.path("thinking").path("type").asText()).isEqualTo("disabled");
                    assertPaired(body, "sql-" + (first-2), "sql-" + (first-1));
                }
            }).andRespond(ok(reply(prefix + round, nums(round + 1), Map.of("tool_calls", List.of(
                    call("sql-" + first,"validate_sql", Map.of("sql", "SELECT " + first)),
                    call("sql-" + second,"validate_sql", Map.of("sql", "SELECT " + second)))))));
        }
    }

    @Test void joinQuestionFillsOnlyTheMissingFactAndAnswerReceivesBothSources() throws Exception {
        Login user = login(false); long sid = session(user);
        String inner = "内连接仅返回两表满足连接条件的匹配行。";
        String outer = "左外连接保留左表的未匹配行，右表对应列为 NULL；右外连接反之。";
        String q = "今天老师上课主要讲了多表查询的内外连接，你可以根据老师上课的教材再给我详细介绍一遍吗？";
        model().andExpect(req -> assertThat(wire(req).path("tools").toString()).contains("数据库课程教材与业务指标字典", "gap"))
                .andRespond(ok(reply("join-1",nums(2),Map.of("tool_calls",List.of(
                        call("k1","search_knowledge_base",Map.of("query","多表查询 内外连接")))))));
        server.expect(requestTo(KB)).andExpect(jsonPath("$.query").value("多表查询 内外连接"))
                .andRespond(ok(passages("课程资料.pdf",inner)));
        model().andExpect(req -> assertThat(observations(wire(req))).contains(inner).doesNotContain(outer))
                .andRespond(ok(reply("join-2",nums(3),Map.of("tool_calls",List.of(
                        call("k2","search_knowledge_base",Map.of("query","左右外连接 未匹配行 NULL","gap","缺少外连接如何处理未匹配行")))))));
        server.expect(requestTo(KB)).andExpect(jsonPath("$.query").value("左右外连接 未匹配行 NULL"))
                .andRespond(ok(passages("课程资料.pdf",inner,outer)));
        model().andExpect(req -> {
            var body = wire(req); assertPaired(body, "k2");
            String results = observations(body);
            assertThat(results).contains(inner,outer,"课程资料.pdf"); assertThat(results.indexOf(inner)).isEqualTo(results.lastIndexOf(inner));
            assertThat(body.path("messages").toString()).contains("补充示例", "不要冒充资料原文");
        }).andRespond(ok(reply("join-final",nums(7),Map.of("content",inner + outer + "（课程资料.pdf）\n补充示例：学生与选课表。"))));
        JsonNode answer = request(user,"POST","/chat/send",Map.of("message",q,"sessionId",sid,"knowledgeMode","AUTO"),200);
        assertThat(answer.path("reply").asText()).contains(inner,outer,"补充示例");
        assertThat(answer.path("knowledgeFragments").asInt()).isEqualTo(2);
        var t = queries.turns(user.uid,sid,0,1,10,"").items().get(0);
        assertThat(t.period().searches()).isEqualTo(2); assertThat(t.item().kbStopReason()).isEqualTo("EVIDENCE_ACCEPTED");
        var calls = queries.calls(user.uid,sid,t.item().id(),1,10);
        assertThat(calls.items()).filteredOn(c -> "ZHIPU".equals(c.provider())).extracting(DashboardData.Call::newFragments).containsExactly(1,1);
        assertThat(calls.turn().state()).isEqualTo("COMPLETED");
    }

    @Test void nonTextbookQuerySkipsParallelSearchStopsOnNoNoveltyAndKeepsOtherToolsAndEvidence() throws Exception {
        Login admin = login(true); long sid = session(admin);
        String source = "Metric A = paid customers";
        model().andExpect(req -> {
            var body = wire(req); assertThat(body.path("tools").toString()).contains("业务指标字典");
        }).andRespond(ok(reply("metrics-1",nums(1),Map.of("tool_calls",List.of(
                call("m1","search_knowledge_base",Map.of("query","活跃客户的统计口径")),
                call("parallel","search_knowledge_base",Map.of("query","客户口径的其他说法")))))));
        server.expect(requestTo(KB)).andExpect(jsonPath("$.query").value("活跃客户的统计口径")).andRespond(ok(passages("指标字典",source)));
        model().andExpect(req -> { var body = wire(req); assertPaired(body,"m1","parallel");
            assertThat(observations(body)).contains(source,"同一决策只检索一次"); })
                .andRespond(ok(reply("metrics-2",nums(2),Map.of("tool_calls",List.of(
                        call("m2","search_knowledge_base",Map.of("query","客户退款处理","gap","退款客户是否排除")))))));
        server.expect(requestTo(KB)).andExpect(jsonPath("$.query").value("客户退款处理")).andRespond(ok(passages("另一份资料", "Metric   A = paid customers")));
        model().andExpect(req -> { var body = wire(req); assertPaired(body,"m2");
            assertThat(body.path("tools").toString()).doesNotContain("search_knowledge_base").contains("validate_sql");
            assertThat(observations(body)).contains(source,"新增 0 个"); })
                .andRespond(ok(reply("metrics-3",nums(3),Map.of("tool_calls",List.of(call("validate","validate_sql",Map.of("sql","SELECT 1")))))));
        model().andExpect(req -> { var body = wire(req); assertPaired(body,"m2","validate");
            assertThat(observations(body)).contains(source,"SQL 校验通过"); })
                .andRespond(ok(reply("metrics-end",nums(4),Map.of("content","现有资料没有说明退款的处理方式。"))));
        var answer = request(admin,"POST","/chat/send",Map.of("sessionId",sid,"message","活跃客户里退款的怎么算？顺便帮我校验 SELECT 1。"),200);
        assertThat(answer.path("knowledgeFragments").asInt()).isOne();
        var t = queries.turns(admin.uid,sid,0,1,10,"").items().get(0);
        assertThat(t.period().searches()).isEqualTo(2); assertThat(t.period().tokens()).isEqualTo(10);
        assertThat(t.item().stopReason()).isEqualTo("MODEL_ANSWER"); assertThat(t.item().kbStopReason()).isEqualTo("NO_NEW_EVIDENCE");
        var calls = get(admin,DASH + "/users/" + admin.uid + "/sessions/" + sid + "/turns/" + t.item().id() + "/calls");
        assertThat(calls.toString()).doesNotContain(source,"指标字典","退款处理","SELECT 1","活跃客户");
        assertThat(calls.path("turn").path("kbStopReason").asText()).isEqualTo("NO_NEW_EVIDENCE");
        assertThat(queries.calls(admin.uid,sid,t.item().id(),1,10).items()).filteredOn(c -> "ZHIPU".equals(c.provider()))
                .extracting(DashboardData.Call::newFragments).containsExactlyInAnyOrder(1,0);
    }

    // The supplier is simulated, but acquisition uses real metadata and SELECTs on a separate local JDBC database.
    private static final String SCHEMA = "inspect_database_schema", EXEC = "execute_readonly_sql";
    private static final String DAILY = "SELECT * FROM mall_daily_summary LIMIT 5";
    private static final String STORE = "SELECT store_label, day_raw FROM mall_store_sample ORDER BY day_raw LIMIT 5";
    private long mall(Login user) {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:mall_" + user.uid + ";DB_CLOSE_DELAY=-1;MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("create table mall_daily_summary(month_raw int, day_raw int, sales_amount int, customer_traffic int)");
        jdbc.execute("create table mall_store_sample(store_label varchar(30), day_raw int)");
        for (int i=1; i<=6; i++) {
            jdbc.update("insert into mall_daily_summary values(12,?,?,?)", i, 700+i, 200+i);
            jdbc.update("insert into mall_store_sample values(?,?)", "sample-store-" + i, i);
        }
        var config = new DataSourceConfig(); config.setUserId(user.uid); config.setName("商场销量"); config.setDbType("mysql");
        config.setHost("unused"); config.setPort(3306); config.setDatabaseName("mall"); config.setUsername("unused"); config.setPassword("unused");
        long id = configs.save(config).getId();
        when(dynamic.getDataSource(argThat(c -> c != null && c.getId().equals(id) && c.getUserId().equals(user.uid)))).thenReturn(ds);
        return id;
    }
    private JsonNode askMall(Login user, long sid, long ds, String mode) throws Exception {
        return request(user,"POST","/chat/send", Map.of("sessionId",sid,"knowledgeMode",mode,"useSqlAgent",true,
                "dataSourceConfigId",ds,"message","结合实际库表讲解内外连接，区分执行记录和教学示例。"),200);
    }
    private void schemaAndTwoQueries(String prefix) throws Exception {
        model().andRespond(ok(reply(prefix+"1",nums(1),Map.of("tool_calls",List.of(call("schema",SCHEMA,Map.of()))))));
        model().andExpect(req -> assertThat(observations(wire(req))).contains("mall_daily_summary","mall_store_sample"))
                .andRespond(ok(reply(prefix+"2",nums(1),Map.of("tool_calls",List.of(call("a",EXEC,Map.of("sql",DAILY)),call("b",EXEC,Map.of("sql",STORE)))))));
    }
    private List<JsonNode> receipts(JsonNode body) throws java.io.IOException {
        List<JsonNode> result = new ArrayList<>();
        for (String line : observations(body).split("\n")) if (line.startsWith("{\"source_observation_id\"")) result.add(json.readTree(line));
        return result;
    }
    private void assertMallEvidence(JsonNode body) throws java.io.IOException {
        var entries = receipts(body);
        assertThat(entries).hasSize(3); // no duplication of whole receipts when a schema call is replayed
        assertThat(entries.stream().map(e -> e.path("source_observation_id").asLong())).doesNotHaveDuplicates();
        var schema = entries.stream().filter(e -> "schema".equals(e.path("kind").asText())).findFirst().orElseThrow().path("result");
        assertThat(schema.path("tables").toString()).contains("mall_daily_summary","mall_store_sample","month_raw","day_raw","sales_amount","customer_traffic","store_label");
        var sqls = entries.stream().filter(e -> "executed_sql".equals(e.path("kind").asText())).map(e -> e.path("result")).toList();
        assertThat(sqls).extracting(e -> e.path("sql").asText()).containsExactlyInAnyOrder(DAILY,STORE);
        for (var e : sqls) {
            assertThat(e.path("rows").size()).isEqualTo(5);
            if (e.path("sql").asText().equals(DAILY)) assertThat(e.path("rows").get(4).path("sales_amount").asInt()).isEqualTo(705);
            else assertThat(e.path("rows").get(4).path("store_label").asText()).isEqualTo("sample-store-5");
        }
        for (var msg : body.path("messages")) if ("system".equals(msg.path("role").asText()))
            assertThat(msg.path("content").asText()).doesNotContain("mall_daily_summary", "sample-store-5");
    }

    @Test void firstSchemaRepeatReplaysBothSqlReceiptsAndLeavesToolsAvailable() throws Exception {
        Login u = login(true); long sid = session(u), ds = mall(u);
        schemaAndTwoQueries("mall-normal");
        model().andExpect(req -> {assertPaired(wire(req),"a","b"); assertMallEvidence(wire(req));})
                .andRespond(ok(reply("mall-r",nums(1),Map.of("tool_calls",List.of(call("again",SCHEMA,Map.of()))))));
        model().andExpect(req -> { var b=wire(req); assertPaired(b,"again"); assertMallEvidence(b);
            assertThat(b.path("tools").toString()).contains(EXEC,"read_database_evidence"); })
                .andRespond(ok(reply("mall-final",nums(2),Map.of("content","实际查询为两条样本读取。以下 JOIN 为未执行的教学示例。"))));
        var answer = askMall(u,sid,ds,"OFF");
        verify(dynamic,times(3)).getDataSource(any());
        assertThat(answer.path("sqlGenerated").asText()).isEqualTo(STORE);
        assertThat(answer.path("sqlResults").size()).isEqualTo(5);
        assertThat(answer.path("agentSteps").toString()).contains("reused", "来源观察").doesNotContain("重复查询已阻止");
        var t = queries.turns(u.uid,sid,0,1,10,"").items().getFirst();
        assertThat(t.item().dbEvidenceCount()).isEqualTo(3); assertThat(t.item().dbReuseCount()).isOne();
        assertThat(t.item().stopReason()).isEqualTo("MODEL_ANSWER"); assertThat(t.period().tokens()).isEqualTo(5);
        assertThat(queries.calls(u.uid,sid,t.item().id(),1,10).total()).isEqualTo(4);
        assertThat(get(u,DASH+"/users/"+u.uid+"/sessions/"+sid+"/turns/"+t.item().id()+"/calls").toString()).doesNotContain("mall_daily_summary","sample-store-5",STORE);
    }

    @Test void forcedFinalKeepsBothDatabasesSamplesAndKnowledgeEvenAfterOtherToolsIntervene() throws Exception {
        Login u=login(false); long sid=session(u), ds=mall(u);
        schemaAndTwoQueries("mall-mix");
        model().andRespond(ok(reply("mall-mix3",nums(1),Map.of("tool_calls",List.of(call("again",SCHEMA,Map.of()),
                call("kb","search_knowledge_base",Map.of("query","外连接")))))));
        server.expect(requestTo(KB)).andRespond(ok(passages("课程", "保留未匹配行的教材证据")));
        model().andExpect(req -> {assertMallEvidence(wire(req)); assertThat(observations(wire(req))).contains("保留未匹配行的教材证据");})
                .andRespond(ok(reply("mall-mix4",nums(1),Map.of("tool_calls",List.of(call("v1","validate_sql",Map.of("sql","SELECT 1")),
                        call("v2","validate_sql",Map.of("sql","SELECT 2")))))));
        model().andExpect(req -> {var b=wire(req); assertPaired(b,"kb","v1","v2"); assertMallEvidence(b);
                    assertThat(observations(b)).contains("保留未匹配行的教材证据"); assertThat(b.has("tools")).isFalse();
                    assertThat(b.path("thinking").path("type").asText()).isEqualTo("disabled");})
                .andRespond(ok(reply("mall-mix-final",nums(1),Map.of("content","已根据本轮证据作答。"))));
        askMall(u,sid,ds,"AUTO"); verify(dynamic,times(3)).getDataSource(any());
        var t=queries.turns(u.uid,sid,0,1,10,"").items().getFirst();
        assertThat(t.item().stopReason()).isEqualTo("TOOL_BUDGET"); assertThat(t.item().dbReuseCount()).isOne();
        assertThat(t.period().searches()).isOne(); assertThat(t.period().modelCalls()).isEqualTo(5);
    }

    @Test void repeatedSqlReplaysEventuallyStopWithoutMergingDifferentStringLiteralsOrInventingEmptyRows() throws Exception {
        Login u=login(false); long sid=session(u), ds=mall(u);
        String one="SELECT 'x  y' AS spelling", two="SELECT 'x y' AS spelling", empty="SELECT customer_traffic AS hits FROM mall_daily_summary WHERE 1=0";
        model().andRespond(ok(reply("ident1",nums(1),Map.of("tool_calls",List.of(call("x",EXEC,Map.of("sql",one)),call("y",EXEC,Map.of("sql",two)),call("z",EXEC,Map.of("sql",empty)))))));
        for(int i=1;i<=2;i++) model().andExpect(jsonPath("$.tools").isArray()).andRespond(ok(reply("repeat"+i,nums(1),Map.of("tool_calls",List.of(call("r"+i,EXEC,Map.of("sql",one)))))));
        model().andExpect(req -> {var b=wire(req); assertThat(b.has("tools")).isFalse(); assertPaired(b,"r2");
            var data=receipts(b).stream().map(e->e.path("result")).toList();
            assertThat(data).hasSize(3); assertThat(data).extracting(e->e.path("sql").asText()).containsExactlyInAnyOrder(one,two,empty);
            var zero=data.stream().filter(e->e.path("sql").asText().equals(empty)).findFirst().orElseThrow();
            assertThat(zero.path("columns").get(0).asText()).isEqualTo("hits"); assertThat(zero.path("rows").size()).isZero(); })
                .andRespond(ok(reply("ident-end",nums(1),Map.of("content","按已有数据回答。"))));
        var answer=askMall(u,sid,ds,"OFF"); verify(dynamic,times(3)).getDataSource(any());
        assertThat(answer.path("sqlGenerated").asText()).isEqualTo(empty); // replay did not overwrite last *actual* execution
        var t=queries.turns(u.uid,sid,0,1,10,"").items().getFirst().item();
        assertThat(t.stopReason()).isEqualTo("DATABASE_NO_PROGRESS"); assertThat(t.dbReuseCount()).isEqualTo(2);
    }

    @Test void tightBudgetCanPageALaterSampleWithoutJdbcAndKeepItInTheForcedFinalHttpBody() throws Exception {
        Login u=login(false); long sid=session(u), ds=mall(u);
        int previous=contextProperties.getToolLoopReserveTokens();
        try {
            contextProperties.setToolLoopReserveTokens(1250);
            String sql="SELECT day_raw, REPEAT('a',1600) AS notes FROM mall_daily_summary ORDER BY day_raw";
            model().andRespond(ok(reply("page1",nums(1),Map.of("tool_calls",List.of(call("large",EXEC,Map.of("sql",sql)))))));
            model().andRespond(req -> {
                var receipt=receipts(wire(req)).getFirst();
                assertThat(receipt.path("context_omitted").asBoolean()).isTrue();
                assertThat(receipt.path("result").path("source_truncated").asBoolean()).isFalse();
                for (var row : receipt.path("result").path("rows")) assertThat(row.path("notes").asText()).hasSize(1600);
                return ok(reply("page2",nums(1),Map.of("tool_calls",List.of(call("page","read_database_evidence",Map.of(
                        "observation_id",receipt.path("source_observation_id").asLong(), "column","day_raw", "offset",4, "limit",1)))))).createResponse(req);
            });
            List<Map<String,Object>> validations=new ArrayList<>();
            for(int i=0;i<5;i++) validations.add(call("check"+i,"validate_sql",Map.of("sql","SELECT "+i)));
            model().andExpect(req -> assertThat(receipts(wire(req)).getFirst().path("result").path("row_offset").asInt()).isEqualTo(4))
                    .andRespond(ok(reply("page3",nums(1),Map.of("tool_calls",validations))));
            model().andExpect(req -> {var b=wire(req); assertThat(b.has("tools")).isFalse();
                assertPaired(b,"check0","check1","check2","check3","check4");
                var result=receipts(b).getFirst().path("result");
                assertThat(result.path("rows_fetched").asInt()).isEqualTo(6); assertThat(result.path("rows").toString()).isEqualTo("[{\"day_raw\":5}]");
                assertThat(result.path("sql").textValue()).isEqualTo(sql);
            }).andRespond(ok(reply("page-final",nums(1),Map.of("content","第 5 行的 day_raw 为 5。"))));
            askMall(u,sid,ds,"OFF"); verify(dynamic,times(1)).getDataSource(any());
        } finally { contextProperties.setToolLoopReserveTokens(previous); }
    }

    @Test void impossibleProtocolBudgetReturnsVerifiedLocalPartialWithoutAnotherSupplierReceipt() throws Exception {
        Login u=login(false); long sid=session(u), ds=mall(u);
        int previous=contextProperties.getMaxInputTokens();
        try {
            contextProperties.setMaxInputTokens(5000);
            String huge="SELECT '" + "k".repeat(24000) + "' AS long_cell";
            model().andRespond(ok(reply("oversize",nums(9),Map.of("tool_calls",List.of(call("long",EXEC,Map.of("sql",huge)))))));
            var answer=askMall(u,sid,ds,"OFF"); verify(dynamic,times(1)).getDataSource(any());
            assertThat(answer.path("reply").asText()).contains("没有再向模型发送", "返回 1 行");
            assertThat(answer.path("agentExecution").path("status").asText()).isEqualTo("INCOMPLETE");
            var t=queries.turns(u.uid,sid,0,1,10,"").items().getFirst();
            assertThat(t.item().stopReason()).isEqualTo("CONTEXT_BUDGET"); assertThat(t.period().modelCalls()).isOne();
            assertThat(t.period().tokens()).isEqualTo(9L);
        } finally {contextProperties.setMaxInputTokens(previous);}
    }

    @Test void failedLaterSqlDoesNotLabelThePreviousRowsAsItsResultsAndRepeatedFailureIsNotASuccess() throws Exception {
        Login u=login(false); long sid=session(u), ds=mall(u);
        String missing="SELECT missing_column FROM mall_daily_summary";
        model().andRespond(ok(reply("fail-then-reuse1",nums(1),Map.of("tool_calls",List.of(call("ok",EXEC,Map.of("sql",DAILY)))))));
        model().andRespond(ok(reply("fail-then-reuse2",nums(1),Map.of("tool_calls",List.of(call("bad",EXEC,Map.of("sql",missing)),call("same-bad",EXEC,Map.of("sql",missing)))))));
        model().andExpect(req -> {var b=wire(req); assertPaired(b,"bad","same-bad");
            assertThat(b.path("tools").toString()).contains(EXEC); assertThat(observations(b)).contains("未重试相同失败请求");
            var originals=receipts(b); assertThat(originals).hasSize(1); assertThat(originals.getFirst().path("result").path("sql").asText()).isEqualTo(DAILY);
        }).andRespond(ok(reply("fail-then-reuse3",nums(1),Map.of("content","只有第一条样本查询成功。"))));
        var answer=askMall(u,sid,ds,"OFF"); verify(dynamic,times(2)).getDataSource(any());
        assertThat(answer.path("sqlGenerated").asText()).isEqualTo(missing); assertThat(answer.path("sqlExecutionSuccess").asBoolean()).isFalse();
        assertThat(answer.path("sqlResults").isArray()).isFalse();
        var t=queries.turns(u.uid,sid,0,1,10,"").items().getFirst().item();
        assertThat(t.dbEvidenceCount()).isOne(); assertThat(t.dbReuseCount()).isZero();
    }

    @Test void anotherUsersTurnCanNeitherReadAnOriginalIdNorAcquireTheOwnersSchema() throws Exception {
        Login owner=login(false), other=login(false); long owned=session(owner), foreign=session(other), ds=mall(owner);
        var original=new java.util.concurrent.atomic.AtomicLong();
        model().andRespond(ok(reply("owner1",nums(1),Map.of("tool_calls",List.of(call("q",EXEC,Map.of("sql",STORE)))))));
        model().andExpect(req -> original.set(receipts(wire(req)).getFirst().path("source_observation_id").asLong()))
                .andRespond(ok(reply("owner2",nums(1),Map.of("content","已采集"))));
        model().andRespond(req -> ok(reply("other1",nums(1),Map.of("tool_calls",List.of(
                call("foreign-page","read_database_evidence",Map.of("observation_id",original.get())), call("foreign-schema",SCHEMA,Map.of()))))).createResponse(req));
        model().andExpect(req -> { var b=wire(req); assertThat(receipts(b)).isEmpty();
            assertThat(observations(b)).contains("证据不可用", "无权使用").doesNotContain("sample-store-5", "mall_daily_summary"); })
                .andRespond(ok(reply("other2",nums(1),Map.of("content","没有可用的已授权数据库证据。"))));
        askMall(owner,owned,ds,"OFF"); askMall(other,foreign,ds,"OFF");
        assertThat(original.get()).isPositive(); verify(dynamic,times(1)).getDataSource(any());
        var t=queries.turns(other.uid,foreign,0,1,10,"").items().getFirst().item();
        assertThat(t.dbEvidenceCount()).isZero(); assertThat(t.dbReuseCount()).isZero();
    }

    private JsonNode wire(org.springframework.http.client.ClientHttpRequest request) throws java.io.IOException {
        return json.readTree(((MockClientHttpRequest)request).getBodyAsString());
    }
    private String observations(JsonNode body) {
        List<String> texts = new ArrayList<>();
        for (var m : body.path("messages")) if ("tool".equals(m.path("role").asText())) texts.add(m.path("content").asText());
        return String.join("\n", texts);
    }
    private void assertPaired(JsonNode body, String... ids) {
        List<String> calls = new ArrayList<>(), results = new ArrayList<>(), pending = new ArrayList<>();
        for (var m : body.path("messages")) {
            if ("tool".equals(m.path("role").asText())) {
                String id = m.path("tool_call_id").asText(); assertThat(pending.remove(id)).isTrue(); results.add(id);
            } else {
                assertThat(pending).isEmpty();
                for (var c : m.path("tool_calls")) { String id = c.path("id").asText(); calls.add(id); pending.add(id); }
            }
        }
        assertThat(pending).isEmpty(); assertThat(calls).containsExactly(ids); assertThat(results).containsExactly(ids);
    }
    private Map<String,Object> call(String id, String tool, Map<String,?> args) throws com.fasterxml.jackson.core.JsonProcessingException {
        return Map.of("id",id,"type","function","function", Map.of("name",tool,"arguments",json.writeValueAsString(args)));
    }
    private String passages(String doc, String... fragments) throws Exception {
        return json.writeValueAsString(Map.of("code",200,"data",Arrays.stream(fragments).map(text -> Map.of("text",text,"metadata",Map.of("doc_name",doc))).toList()));
    }

    private ResponseActions model() { return server.expect(requestTo(MODEL)); }
    private static org.springframework.test.web.client.response.DefaultResponseCreator ok(String body) { return withSuccess(body,MediaType.APPLICATION_JSON); }
    private static Map<String,Integer> nums(int total) { return Map.of("prompt_tokens",total,"completion_tokens",0,"total_tokens",total,"prompt_cache_hit_tokens",0,"prompt_cache_miss_tokens",total); }
    private static Map<String,Object> toolCall() { return Map.of("tool_calls",List.of(Map.of("type","function","id","call-1","function",
            Map.of("name","search_knowledge_base","arguments","{\"query\":\"private search\"}")))); }
    private String reply(String id, Map<String,Integer> usage, Map<String,?> message) throws com.fasterxml.jackson.core.JsonProcessingException {
        Map<String,Object> result = new LinkedHashMap<>(); result.put("id",id); result.put("model","test-model");
        result.put("choices",List.of(Map.of("message",message))); if (usage!=null) result.put("usage",usage);
        return json.writeValueAsString(result);
    }
    private Login login(boolean admin) throws Exception {
        String name = "meter" + System.nanoTime();
        request(null,"POST","/users/register",Map.of("username",name,"password","secret123", "accountType",admin?"ADMIN":"USER",
                "adminRegistrationKey",admin?"test-admin-registration-key":""),200);
        JsonNode data = request(null,"POST","/users/login",Map.of("username",name,"password","secret123"),200);
        return new Login(data.path("user").path("userId").asLong(),data.path("token").asText(),name);
    }
    private long session(Login who) throws Exception {return request(who,"POST","/chat/session/create",Map.of("title", PRIVATE),200).path("id").asLong();}
    private JsonNode send(Login who, long sid, String mode) throws Exception {
        Map<String,Object> body = new HashMap<>(Map.of("sessionId",sid,"message",PRIVATE)); if(mode!=null) body.put("knowledgeMode",mode);
        JsonNode data = request(who,"POST","/chat/send", body,200); server.verify(); server.reset(); return data;
    }
    private void failedSend(Login who,long sid) throws Exception {
        request(who,"POST","/chat/send",Map.of("message",PRIVATE,"sessionId",sid),502); server.verify(); server.reset();
    }
    private JsonNode get(Login who, String path) throws Exception { return request(who,"GET",path,null,200); }
    private JsonNode request(Login who, String method, String path, Object body, int status) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api"+path));
        if (who != null) builder.header("satoken",who.token);
        if (body != null) builder.header("Content-Type","application/json");
        builder.method(method,body==null? HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s",method,path,response.body()).isEqualTo(status);
        return json.readTree(response.body()).path("data");
    }
}
