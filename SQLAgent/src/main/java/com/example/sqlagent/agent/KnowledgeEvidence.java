package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentTokenEstimator;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** One accepted message owns one buffer. No queries, gaps, excerpts or fingerprints enter analytics. */
public final class KnowledgeEvidence {
    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    private static final int EXCERPTS_PER_BATCH = 5;
    private final Set<String> queries = new HashSet<>();
    private final Set<String> gaps = new HashSet<>();
    private final Set<String> fragments = new HashSet<>();
    private final List<List<Excerpt>> batches = new ArrayList<>();
    private StopReason closed;

    public StopReason closedReason() { return closed; }
    public int size() { return fragments.size(); }
    public int searches() { return queries.size(); }
    public void close(StopReason why) { if (closed == null) closed = why; }

    /** Gate before supplier I/O. The first search (including REQUIRED prefetch) need not specify a gap. */
    public StopReason admit(String query, String gap) {
        if (closed != null) return closed;
        String q = normalize(query).toLowerCase(Locale.ROOT);
        String g = normalize(gap).toLowerCase(Locale.ROOT);
        if (queries.contains(q)) close(StopReason.REPEATED_QUERY);
        else if (!queries.isEmpty() && (g.isEmpty() || !gaps.add(g))) close(StopReason.MISSING_GAP);
        if (closed == null) queries.add(q);
        return closed;
    }

    /** Count every distinct passage, even when the model only has room for a bounded excerpt. */
    public int merge(List<KnowledgeBaseResult.Source> sources, int searchLimit) {
        int before = size();
        List<Excerpt> ranked = new ArrayList<>();
        Set<String> inBatch = new HashSet<>();
        for (var source : sources.stream().sorted(Comparator.comparingDouble(KnowledgeBaseResult.Source::score).reversed()).toList()) {
            String key = fingerprint(source.text());
            if (inBatch.add(key)) {
                boolean fresh = fragments.add(key);
                ranked.add(new Excerpt(key, "【" + shorten(source.documentName(), 100) + "】" + shorten(source.text(), 1200), fresh));
            }
        }
        if (!ranked.isEmpty()) {
            // Prefer new evidence for this gap; if no new evidence, the targeted lookup can still resurface
            // an old passage which ranked too low to fit in the initial model context.
            batches.add(ranked.stream().sorted(Comparator.comparing(Excerpt::fresh).reversed())
                    .limit(EXCERPTS_PER_BATCH).toList());
        }
        int added = size() - before;
        if (added == 0 && searches() > 1) close(StopReason.NO_NEW_EVIDENCE);
        if (searches() >= searchLimit) close(StopReason.KNOWLEDGE_LIMIT);
        return added;
    }

    private List<String> excerpts() {
        // Interleave best passages from different gaps before their lower-ranked passages.
        var unique = new LinkedHashMap<String, String>();
        for (int rank = 0; rank < EXCERPTS_PER_BATCH; rank++) {
            for (var batch : batches) {
                if (rank < batch.size()) {
                    Excerpt item = batch.get(rank);
                    unique.putIfAbsent(item.key(), item.display());
                }
            }
        }
        return List.copyOf(unique.values());
    }

    public String preview() { return String.join("\n", excerpts()); }

    public String forModel(AgentTokenEstimator estimator, int budget) {
        List<String> all = excerpts();
        if (all.isEmpty() || budget < 64) return "";
        int slots = Math.min(all.size(), Math.max(batches.size(), budget / 90));
        int each = (budget - slots) / slots;
        var lines = all.subList(0, slots).stream().map(line -> estimator.truncateToTokens(line, each)).toList();
        return estimator.truncateToTokens(String.join("\n", lines), budget);
    }

    private static String shorten(String s, int n) {
        if (s.length() <= n) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(n - 1)) ? n - 1 : n) + "…";
    }

    static String normalize(String s) { return s == null ? "" : SPACE.matcher(s).replaceAll(" ").strip(); }

    private static String fingerprint(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalize(s).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private record Excerpt(String key, String display, boolean fresh) {}
}
