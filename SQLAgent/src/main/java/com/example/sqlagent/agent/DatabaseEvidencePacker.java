package com.example.sqlagent.agent;

import com.example.sqlagent.agent.DatabaseEvidence.Receipt;
import com.example.sqlagent.agent.DatabaseEvidence.View;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;

import java.util.*;

/** Projects immutable observations, not model-written summaries. Never slices SQL, identifiers, cells or JSON. */
final class DatabaseEvidencePacker {
    private final AgentTokenEstimator tokens;
    private final Map<Long, Full> complete = new HashMap<>();
    private record Full(String text, int cost) {}
    DatabaseEvidencePacker(AgentTokenEstimator tokens) { this.tokens = tokens; }

    Map<View, String> pack(DatabaseEvidence db, int budget, String question) {
        Map<View, String> result = new LinkedHashMap<>();
        if (db.size() == 0) return result;
        StringBuilder focus = new StringBuilder(question);
        List<Receipt> waiting = new ArrayList<>(db.receipts());
        for (var r : waiting) {
            complete.computeIfAbsent(r.id(), ignored -> {
                if (r.payload().path("rows").size() > rowLimit(r.payload())) return new Full(null, Integer.MAX_VALUE);
                String json = header(r).put("context_omitted", false).set("result", r.payload()).toString();
                return new Full(json, tokens.estimateText(json));
            });
            if (DatabaseEvidence.SQL.equals(r.key().tool())) focus.append('\n').append(r.payload().path("sql").textValue());
        }
        // Give every original a share; unused space from small receipts is available to larger ones.
        waiting.sort(Comparator.comparingInt(r -> complete.get(r.id()).cost));
        String relevant = focus.toString().toLowerCase(Locale.ROOT);
        int left = budget, sourcesLeft = waiting.size();
        for (var r : waiting) {
            int share = Math.max(0, left / sourcesLeft--);
            var full = complete.get(r.id());
            if (full.cost <= share) {
                result.put(View.whole(r.id()), full.text);
                left -= full.cost;
                continue;
            }
            // Earlier targeted pages stay pinned too. A complete canonical receipt subsumes all its pages.
            var pages = db.pinnedPages().stream().filter(v -> v.sourceId() == r.id()).toList();
            if (pages.isEmpty()) pages = List.of(View.whole(r.id()));
            int pagesLeft = pages.size();
            for (var v : pages) {
                String text = project(r, v, Math.max(0, share / pagesLeft--), relevant);
                result.put(v, text);
                int cost = tokens.estimateText(text);
                left -= cost; share -= cost;
            }
        }
        return result;
    }

    private static int rowLimit(JsonNode data) { return Math.max(1, data.path("model_row_limit").asInt(Integer.MAX_VALUE)); }

    private ObjectNode header(Receipt r) {
        return JsonNodeFactory.instance.objectNode().put("source_observation_id", r.id())
                .put("kind", DatabaseEvidence.SQL.equals(r.key().tool()) ? "executed_sql" : "schema")
                .put("data_source_id", r.datasource()).put("observed_at", r.capturedAt().toString());
    }

    private String project(Receipt r, View view, int budget, String focus) {
        var out = header(r).put("context_omitted", true);
        JsonNode original = r.payload();
        var data = out.putObject("result").put("source_truncated", original.path("source_truncated").asBoolean());
        if (DatabaseEvidence.SQL.equals(r.key().tool())) {
            data.put("cells_abbreviated", original.path("cells_abbreviated").asBoolean());
            data.set("rows_fetched", original.get("rows_fetched"));
            data.set("rows_captured", original.get("rows_captured"));
            data.put("row_offset", view.offset()).put("sql_omitted", true)
                    .put("columns_captured", original.path("columns").size());
            if (view.column() != null) data.put("projected_column", view.column());
            var cols = data.putArray("columns");
            var rows = data.putArray("rows");
            var space = new Space(budget - tokens.estimateText(out.toString()));
            if (space.take(original.path("sql"))) { data.set("sql", original.get("sql")); data.remove("sql_omitted"); }
            for (var c : original.path("columns")) {
                if (view.column() != null && !view.column().equals(c.asText())) continue;
                if (!space.take(c)) break;
                cols.add(c);
            }
            var all = original.path("rows");
            int end = view.offset() + Math.min(rowLimit(original), Math.min(view.limit(), all.size() - view.offset()));
            for (int i = view.offset(); i < end; i++) {
                JsonNode row = all.get(i);
                if (view.column() != null) {
                    if (!row.has(view.column())) break;
                    row = JsonNodeFactory.instance.objectNode().set(view.column(), row.get(view.column()));
                }
                if (!space.take(row)) break;
                rows.add(row);
            }
            // A narrow sample does not erase evidence of which other columns the original SELECT returned.
            if (view.column() != null) for (var c : original.path("columns")) {
                if (!view.column().equals(c.asText()) && space.take(c)) cols.add(c);
            }
        } else {
            data.set("database", original.get("database")); data.set("scope_table", original.get("scope_table"));
            var all = original.path("tables");
            data.put("tables_captured", all.size());
            var shown = data.putArray("tables");
            var index = data.putArray("other_table_names");
            List<JsonNode> candidates = new ArrayList<>();
            if (view.table() != null) {
                for (var t : all) if (view.table().equals(t.path("name").textValue())) candidates.add(t);
            } else {
                int end = view.offset() + Math.min(view.limit(), all.size() - view.offset());
                for (int i = view.offset(); i < end; i++) candidates.add(all.get(i));
                if (view.isWhole()) candidates.sort(Comparator.comparing(t -> !focus.contains(t.path("name").asText().toLowerCase(Locale.ROOT))));
            }
            var space = new Space(budget - tokens.estimateText(out.toString()));
            for (var t : candidates) {
                var table = JsonNodeFactory.instance.objectNode();
                table.set("name", t.get("name")); table.set("type", t.get("type"));
                if (t.has("catalog")) table.set("catalog", t.get("catalog"));
                if (t.has("schema")) table.set("schema", t.get("schema"));
                table.set("columns_truncated", t.get("columns_truncated"));
                var columns = t.path("columns");
                int start = view.table() != null ? view.offset() : 0;
                table.put("columns_captured", columns.size()).put("column_offset", start);
                var selected = table.putArray("columns");
                if (!space.take(table)) break;
                shown.add(table);
                int end = view.table() == null ? columns.size() : start + Math.min(view.limit(), columns.size() - start);
                for (int i = start; i < end; i++) {
                    var c = columns.get(i);
                    if (!space.take(c)) break;
                    selected.add(c);
                }
            }
            Set<String> names = new HashSet<>();
            for (var t : shown) names.add(t.path("name").asText());
            for (var t : all) if (!names.contains(t.path("name").asText()) && space.take(t.path("name"))) index.add(t.path("name"));
        }
        String packed = out.toString();
        if (tokens.estimateText(packed) <= budget) return packed;
        // Even if one receipt has gigantic identifiers, never print a plausible-looking partial name.
        return JsonNodeFactory.instance.objectNode().put("source_observation_id", r.id()).put("kind", out.path("kind").textValue())
                .put("omitted", "context_budget").toString();
    }

    private final class Space {
        int remaining;
        Space(int remaining) { this.remaining = remaining; }
        boolean take(JsonNode value) {
            if (remaining <= 0 || value == null) return false;
            int cost = tokens.estimateText(value.toString()) + 2;
            if (cost > remaining) return false;
            remaining -= cost;
            return true;
        }
    }
}
