package com.example.sqlagent.agent;

import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.tool.AgentToolContext;
import com.example.sqlagent.agent.tool.AgentToolResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.*;

/** Owned by one execute() invocation. IDs resolve only against its successful, authorized reads. */
public final class DatabaseEvidence {
    public static final String SCHEMA = "inspect_database_schema", SQL = "execute_readonly_sql", READ = "read_database_evidence";
    private static final int MAX_PAGES = 8;
    private static final Set<String> PAGE_ARGS = Set.of("observation_id", "table_name", "column", "offset", "limit");
    record Key(String tool, String argument) {}
    public record View(long sourceId, String table, String column, int offset, int limit) {
        static View whole(long id) { return new View(id, null, null, 0, Integer.MAX_VALUE); }
        boolean isWhole() { return table == null && column == null && limit == Integer.MAX_VALUE; }
    }
    record Receipt(long id, Key key, Long datasource, LocalDateTime capturedAt, JsonNode payload) {}
    private static final class Attempts {
        Long latest, failure;
        boolean refreshed, retryable;
        int failures;
        String failureSummary;
    }

    private final ObjectMapper mapper;
    private final long userId, turnId;
    private final Long sessionId, datasource;
    private final Map<Key, Attempts> attempts = new HashMap<>();
    private final Map<Long, Receipt> receipts = new LinkedHashMap<>();
    private final Set<View> pages = new LinkedHashSet<>();
    private int reuses;

    public DatabaseEvidence(ObjectMapper mapper, AgentToolContext owner) {
        this.mapper = mapper;
        userId = owner.userId(); sessionId = owner.sessionId(); turnId = owner.turnId(); datasource = owner.dataSourceConfigId();
    }
    static boolean isPhysical(String name) { return SCHEMA.equals(name) || SQL.equals(name); }
    static boolean isDatabase(String name) { return isPhysical(name) || READ.equals(name); }
    int size() { return receipts.size(); }
    int reuses() { return reuses; }
    int pages() { return pages.size(); }
    Collection<Receipt> receipts() { return Collections.unmodifiableCollection(receipts.values()); }
    Set<View> pinnedPages() { return Collections.unmodifiableSet(pages); }
    View source(Long id) { return receipts.containsKey(id) ? View.whole(id) : null; }

    /** Use the exact decoded SQL, including whitespace/comments inside literals. False misses are safe. */
    static Key key(String tool, JsonNode args) {
        if (args == null || !args.isObject() || (args.has("refresh") && !args.get("refresh").isBoolean())) return null;
        String field = SCHEMA.equals(tool) ? "table_name" : "sql";
        if (!isPhysical(tool) || (args.size() > (args.has(field) ? 1 : 0) + (args.has("refresh") ? 1 : 0))) return null;
        JsonNode value = args.get(field);
        if (SCHEMA.equals(tool) && (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank()))) return new Key(tool, "");
        return value != null && value.isTextual() && !value.asText().isBlank() ? new Key(tool, value.textValue()) : null;
    }

    /** null means execute through the normal whitelist, ownership and SQL safety checks. */
    AgentToolResult before(Key key, boolean refresh) {
        var a = attempts.get(key);
        if (a == null) {
            // A whole-schema observation can also answer an exact table request if all its columns were captured.
            if (!refresh && SCHEMA.equals(key.tool) && !key.argument.isEmpty()) {
                var all = attempts.get(new Key(SCHEMA, ""));
                if (all != null && all.latest != null) {
                    var matches = matchingTables(receipts.get(all.latest), key.argument);
                    if (matches.size() == 1 && !matches.getFirst().path("columns_truncated").asBoolean()) {
                        var view = new View(all.latest, key.argument, null, 0, Integer.MAX_VALUE);
                        if (pages.contains(view) || pages.size() < MAX_PAGES) return reuse(view, "原快照已完整覆盖该表");
                        return reuse(View.whole(all.latest), "分页额度已满，沿用包含该表的原始结构快照");
                    }
                }
            }
            return null;
        }
        if (a.latest != null && !refresh) return reuse(View.whole(a.latest), "沿用原快照；未重新访问数据源" + (a.failure == null ? "" : "，上一次刷新未成功"));
        if (a.failure != null) {
            if (a.retryable && a.failures == 1) return null;
            return AgentToolResult.skipped("未重试相同失败请求", "原观察 #" + a.failure + "（" + a.failureSummary + "）；该失败不可重试或已用完一次重试机会。请修正参数或基于已有证据回答。");
        }
        if (refresh && a.refreshed && a.latest != null) return reuse(View.whole(a.latest), "该范围本轮已经刷新；不再执行，沿用最近成功的快照");
        return null;
    }

    void record(Key key, boolean refresh, AgentObservation observation, AgentToolResult result) {
        if (result.evidenceView() != null) {
            reuses++;
            if (!result.evidenceView().isWhole()) pages.add(result.evidenceView());
        } else if (key != null && result.consumedBudget()) {
            var a = attempts.computeIfAbsent(key, ignored -> new Attempts());
            if (refresh && a.latest != null) a.refreshed = true;
            if (!result.success()) {
                String detail = Objects.requireNonNullElse(result.detail(), result.summary());
                a.failureSummary = detail.length() > 240 ? detail.substring(0, 240) + "…" : detail;
                a.failure = observation.getId(); a.retryable = result.retryable(); a.failures++;
            } else {
                try {
                    JsonNode data = mapper.readTree(result.content());
                    if (data == null || !data.path(SCHEMA.equals(key.tool) ? "tables" : "rows").isArray())
                        throw new IllegalStateException("数据库工具未返回结构化观察");
                    long id = observation.getId();
                    receipts.put(id, new Receipt(id, key, datasource, observation.getCreateTime(), data));
                    a.latest = id; a.failure = null; a.failures = 0;
                } catch (JsonProcessingException e) { throw new IllegalStateException("数据库观察无法解析", e); }
            }
        }
    }

    private AgentToolResult reuse(View view, String reason) {
        var ref = mapper.createObjectNode().put("source_observation_id", view.sourceId()).put("reexecuted", false);
        if (!view.isWhole()) {
            var selection = ref.putObject("selection").put("offset", view.offset());
            if (view.limit() != Integer.MAX_VALUE) selection.put("limit", view.limit());
            if (view.table() != null) selection.put("table_name", view.table());
            if (view.column() != null) selection.put("column", view.column());
        }
        return AgentToolResult.reused(view, ref.toString(), "来源观察 #" + view.sourceId() + "。" + reason + "。");
    }

    private List<JsonNode> matchingTables(Receipt r, String name) {
        var matches = new ArrayList<JsonNode>();
        for (var t : r.payload.path("tables")) if (name.equals(t.path("name").textValue())) matches.add(t);
        return matches;
    }

    public AgentToolResult read(AgentToolContext ctx, JsonNode args) {
        if (args == null || !args.isObject()) return invalidPage();
        for (var it = args.fieldNames(); it.hasNext();) if (!PAGE_ARGS.contains(it.next())) return invalidPage();
        if (ctx.userId() != userId || ctx.turnId() != turnId || !Objects.equals(ctx.sessionId(), sessionId) ||
                datasource == null || !datasource.equals(ctx.dataSourceConfigId()) || !args.path("observation_id").isIntegralNumber() ||
                !args.path("observation_id").canConvertToLong()) return unavailable();
        var r = receipts.get(args.path("observation_id").longValue());
        if (r == null) return unavailable();
        for (String f : List.of("table_name", "column")) if (args.has(f) && !args.get(f).isTextual()) return invalidPage();
        for (String f : List.of("offset", "limit")) if (args.has(f) && !(args.get(f).isIntegralNumber() && args.get(f).canConvertToInt())) return invalidPage();
        int offset = args.path("offset").asInt(0), limit = args.path("limit").asInt(10);
        String table = args.path("table_name").textValue(), col = args.path("column").textValue();
        if (offset < 0 || limit < 1 || limit > 50) return invalidPage();
        JsonNode items;
        if (SCHEMA.equals(r.key.tool)) {
            if (col != null) return invalidPage();
            items = r.payload.path("tables");
            if (table != null) {
                var matches = matchingTables(r, table);
                if (matches.isEmpty()) return AgentToolResult.skipped("快照中没有该表", "如采集被截断，可按准确表名调用 inspect_database_schema。");
                if (matches.size() != 1) return AgentToolResult.skipped("快照中有同名表", "按表的位置分页并核对 catalog/schema，不要假定它们是同一张表。");
                items = matches.getFirst().path("columns");
            }
        } else {
            if (table != null) return invalidPage();
            if (col != null) {
                boolean found = false;
                for (var c : r.payload.path("columns")) if (col.equals(c.textValue())) found = true;
                if (!found) return AgentToolResult.skipped("快照中没有该结果列", "请使用实际返回的列名。");
            }
            items = r.payload.path("rows");
        }
        if (offset > 0 && offset >= items.size()) return AgentToolResult.skipped("超出已采集范围", "此位置没有已保存的证据。未重新查询。");
        View view = new View(r.id, table, col, offset, limit);
        if (!pages.contains(view) && pages.size() >= MAX_PAGES) return AgentToolResult.skipped("已达本轮快照分页上限", "使用已读证据，说明尚缺什么。");
        return reuse(view, "按指定范围回读，不重新查询");
    }

    String localSummary() {
        var text = new StringBuilder("本轮数据库读取已完成，但剩余上下文连工具调用记录和最小证据清单都放不下。没有再向模型发送这次请求。\n\n");
        for (var r : receipts.values()) {
            text.append("- 观察 #").append(r.id).append("：");
            if (SCHEMA.equals(r.key.tool)) text.append("结构快照中采集到 ").append(r.payload.path("tables").size()).append(" 张表或视图");
            else text.append("实际只读查询返回 ").append(r.payload.path("rows_fetched").asInt()).append(" 行，这不是全表记录数");
            if (r.payload.path("source_truncated").asBoolean()) text.append("（采集达到上限）");
            text.append("。\n");
        }
        return text.append("\n这只是已确认的读取记录，不是完整分析。请指定要分析的表或字段，以便缩小范围；不会把未执行的示例写成查询结论。").toString();
    }

    private static AgentToolResult unavailable() { return AgentToolResult.skipped("证据不可用", "只能读取本轮当前数据源的成功采集编号。"); }
    private static AgentToolResult invalidPage() { return AgentToolResult.skipped("快照范围无效", "结构按表及字段位置读取；查询按行位置及可选列读取。offset ≥ 0，limit 为 1–50。"); }
}
