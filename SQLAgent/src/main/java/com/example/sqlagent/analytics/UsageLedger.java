package com.example.sqlagent.analytics;

import com.example.sqlagent.agent.KnowledgeMode;
import com.example.sqlagent.agent.StopReason;
import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatMessageRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Content-free ledger. A turn is one accepted user message, not an AgentRun or an HTTP response. */
@Service
public class UsageLedger implements SmartInitializingSingleton {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate db;
    private final ChatMessageRepository messages;

    private final Clock clock;

    public UsageLedger(JdbcTemplate db, ChatMessageRepository messages, Clock clock) {
        this.clock = clock;
        this.db = db;
        this.messages = messages;
    }

    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZONE); }

    @Override
    public void afterSingletonsInstantiated() {
        db.update("insert into analytics_epoch(id, started_at) values (1, ?) on duplicate key update id=1", now());
    }

    public void trackSession(long userId, long sessionId, boolean existing) {
        db.update("""
                insert into analytics_session(session_id, user_id, existing_session, tracked_at) values (?, ?, ?, ?)
                on duplicate key update session_id=values(session_id)
                """, sessionId, userId, existing, now());
    }

    public void deleteSession(long sessionId) {
        db.update("update analytics_session set deleted_at=? where session_id=? and deleted_at is null", now(), sessionId);
    }

    @Transactional
    public ChatMessage accept(ChatMessage message, KnowledgeMode mode) {
        ChatMessage saved = messages.save(message);
        // Only first post-deployment activity creates a ledger row for a legacy session.
        trackSession(saved.getUserId(), saved.getSessionId(), true);
        LocalDateTime accepted = now();
        db.update("""
                insert into analytics_turn(turn_id, session_id, user_id, accepted_at, activity_day, kb_mode, turn_state, db_evidence_count, db_reuse_count)
                values (?, ?, ?, ?, ?, ?, 'ACCEPTED', 0, 0)
                """, saved.getId(), saved.getSessionId(), saved.getUserId(), accepted, accepted.toLocalDate(), mode.name());
        return saved;
    }

    public void endTurn(long turnId, String state) {
        db.update("update analytics_turn set turn_state=? where turn_id=?", state, turnId);
    }

    public void databaseEvidence(long turnId, int count, int reuses) {
        db.update("update analytics_turn set db_evidence_count=?, db_reuse_count=? where turn_id=?", count, reuses, turnId);
    }

    public void stopReasons(long turnId, StopReason loop, StopReason knowledge) {
        db.update("update analytics_turn set stop_reason=coalesce(?,stop_reason), kb_stop_reason=coalesce(?,kb_stop_reason) where turn_id=?",
                loop == null ? null : loop.name(), knowledge == null ? null : knowledge.name(), turnId);
    }

    public record Attempt(String id, long startNanos) {
        long elapsed() { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos); }
    }

    // These short writes commit independently; no DB transaction spans an upstream HTTP call.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Attempt begin(long turnId, String provider, String purpose, String model, String requestId) {
        String id = UUID.randomUUID().toString();
        db.update("""
                insert into analytics_call(call_id, turn_id, provider, purpose, model_name, request_id, started_at, call_state)
                values (?, ?, ?, ?, ?, ?, ?, 'PENDING')
                """, id, turnId, provider, purpose, limited(model, 128), requestId, now());
        return new Attempt(id, System.nanoTime());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deepSeek(Attempt call, JsonNode response, boolean failed, String purpose) {
        JsonNode usage = response == null ? null : response.get("usage");
        String id = text(response, "id");
        Long total = reportedTokens(usage, "total_tokens");
        String receipt = total != null && id != null ? receiptKey(id) : null;
        try {
            db.update("""
                    update analytics_call set call_state=?, purpose=?, elapsed_ms=?, request_id=?, receipt_key=?,
                    model_name=coalesce(?,model_name), prompt_tokens=?, completion_tokens=?, total_tokens=?,
                    cache_hit_tokens=?, cache_miss_tokens=? where call_id=? and call_state='PENDING'
                    """, failed ? "FAILED" : "OK", purpose, call.elapsed(), limited(id, 191), receipt,
                    limited(text(response, "model"), 128), reportedTokens(usage, "prompt_tokens"), reportedTokens(usage, "completion_tokens"),
                    total, reportedTokens(usage, "prompt_cache_hit_tokens"), reportedTokens(usage, "prompt_cache_miss_tokens"), call.id());
        } catch (DuplicateKeyException duplicateReceipt) {
            // Keep the outbound attempt for diagnostics, but never add the same provider receipt twice.
            db.update("""
                    update analytics_call set call_state='DUPLICATE', purpose=?, request_id=?, elapsed_ms=?
                    where call_id=? and call_state='PENDING'
                    """, purpose, limited(id, 191), call.elapsed(), call.id());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retrieval(Attempt call, String state, Integer returned, Integer usable, Integer fresh) {
        db.update("""
                update analytics_call set call_state=?, elapsed_ms=?, fragment_count=?, usable_fragments=?, new_fragments=?
                where call_id=? and call_state='PENDING'
                """, state, call.elapsed(), returned, usable, fresh, call.id());
    }

    public static Long reportedTokens(JsonNode usage, String field) {
        JsonNode value = usage == null ? null : usage.get(field);
        return value != null && value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0
                ? value.longValue() : null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || !value.isTextual() || value.textValue().isBlank() ? null : value.textValue();
    }

    private static String limited(String text, int limit) {
        return text == null || text.length() <= limit ? text : text.substring(0, limit);
    }

    private static String receiptKey(String id) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
