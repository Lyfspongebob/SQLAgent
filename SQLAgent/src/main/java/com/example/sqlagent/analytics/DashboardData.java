package com.example.sqlagent.analytics;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Deliberately a whitelist, not serialized chat/session/provider entities. */
public final class DashboardData {
    private DashboardData() {}

    public record Stats(long activeUsers, long sessions, long turns, long modelCalls, long confirmedCalls,
                        long unknownCalls, long duplicateCalls, long tokens, long searches, long hits, long misses,
                        long failedSearches, long fragments, Long promptTokens, Long completionTokens,
                        long promptReceipts, long completionReceipts) {
        static final Stats ZERO = new Stats(0,0,0,0,0,0,0,0,0,0,0,0,0,null,null,0,0);
    }
    public record Day(LocalDate date, Stats stats) {} // null: day predates collection, not zero activity
    public record Overview(LocalDateTime trackingSince, LocalDate from, LocalDate through, String timezone,
                           long accounts, long admins, long ordinaryUsers, long todayDau,
                           Stats period, Stats tracked, List<Day> trend) {}
    public interface Identified { long id(); }
    public record Account(long id, String username, String nickname, String role, LocalDateTime registeredAt) implements Identified {}
    public record Session(long id, LocalDateTime trackedAt, LocalDateTime deletedAt, boolean existingSession) implements Identified {}
    public record Turn(long id, LocalDateTime acceptedAt, String knowledgeMode, String state, String stopReason, String kbStopReason, Integer dbEvidenceCount, Integer dbReuseCount) implements Identified {}
    public record Row<T>(T item, Stats period, Stats tracked) {}
    public record Page<T>(int page, int size, long total, List<T> items) {}
    public record CallPage(int page, int size, long total, List<Call> items, Turn turn) {}
    public record Call(String id, String provider, String purpose, String model, String requestId,
                       LocalDateTime startedAt, Long elapsedMs, String state,
                       Long promptTokens, Long completionTokens, Long totalTokens, Long cacheHitTokens,
                       Long cacheMissTokens, Integer fragmentCount, Integer usableFragments, Integer newFragments) {}
}
