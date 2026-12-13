package com.example.sqlagent.analytics;

import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ValidationException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.example.sqlagent.analytics.DashboardData.*;

@Service
@Transactional(readOnly = true)
public class DashboardQueries {
    private final NamedParameterJdbcTemplate db;
    private final Clock clock;
    public DashboardQueries(NamedParameterJdbcTemplate db, Clock clock) { this.db = db; this.clock = clock; }

    // A turn has many calls. Count distinct activity IDs, but sum each individual receipt exactly once.
    private static final String MEASURES = """
            count(distinct t.user_id) as active_users, count(distinct t.session_id) as sessions,
            count(distinct t.turn_id) as turns,
            count(case when c.provider='DEEPSEEK' then 1 end) as model_calls,
            count(c.total_tokens) as confirmed,
            count(case when c.provider='DEEPSEEK' and c.total_tokens is null and c.call_state<>'DUPLICATE' then 1 end) as unknown_calls,
            count(case when c.call_state='DUPLICATE' then 1 end) as duplicates,
            coalesce(sum(c.total_tokens), 0) as tokens,
            count(case when c.provider='ZHIPU' then 1 end) as searches,
            count(case when c.call_state='HIT' then 1 end) as hits, count(case when c.call_state='MISS' then 1 end) as misses,
            count(case when c.provider='ZHIPU' and c.call_state='FAILED' then 1 end) as failed_searches,
            coalesce(sum(c.fragment_count),0) as fragments,
            sum(case when c.total_tokens is not null then c.prompt_tokens end) as prompt_tokens,
            sum(case when c.total_tokens is not null then c.completion_tokens end) as completion_tokens,
            count(case when c.total_tokens is not null then c.prompt_tokens end) as prompt_count,
            count(case when c.total_tokens is not null then c.completion_tokens end) as completion_count
            """;
    private static final String FACTS = " from analytics_turn t left join analytics_call c on c.turn_id=t.turn_id ";
    private static final String DATES = " t.activity_day between :start and :today ";
    private enum Level {
        USER("t.user_id"), SESSION("t.session_id"), TURN("t.turn_id");
        final String column;
        Level(String column) { this.column = column; }
    }

    private static Stats stats(ResultSet r) throws SQLException {
        return new Stats(r.getLong("active_users"), r.getLong("sessions"), r.getLong("turns"), r.getLong("model_calls"),
                r.getLong("confirmed"), r.getLong("unknown_calls"), r.getLong("duplicates"), r.getLong("tokens"),
                r.getLong("searches"), r.getLong("hits"), r.getLong("misses"), r.getLong("failed_searches"), r.getLong("fragments"),
                r.getObject("prompt_tokens",Long.class), r.getObject("completion_tokens",Long.class),
                r.getLong("prompt_count"), r.getLong("completion_count"));
    }

    private record Window(LocalDateTime epoch, LocalDate start, LocalDate today) {
        Map<String,Object> dates() { return Map.of("start", start, "today", today); }
    }
    private Window window(int days) {
        if (days != 0 && days != 7 && days != 14) throw invalid("可选范围：近 7 天、14 天或全部采集期");
        LocalDateTime epoch = db.getJdbcTemplate().queryForObject("select started_at from analytics_epoch where id=1", LocalDateTime.class);
        LocalDate today = LocalDate.now(clock.withZone(UsageLedger.ZONE));
        return new Window(epoch, days == 0 ? epoch.toLocalDate() : today.minusDays(days - 1L), today);
    }

    public Overview overview(int days) {
        Window w = window(days);
        var accounts = db.getJdbcTemplate().queryForObject("""
                select count(*), count(case when user_role='ADMIN' then 1 end), count(case when user_role='USER' then 1 end)
                from sql_agent_users
                """, (r,n) -> new long[]{r.getLong(1), r.getLong(2), r.getLong(3)});
        Stats period = db.queryForObject("select " + MEASURES + FACTS + " where " + DATES, w.dates(), (r,n) -> stats(r));
        Stats tracked = days == 0 ? period : db.queryForObject("select " + MEASURES + FACTS, Map.of(), (r,n) -> stats(r));
        Map<LocalDate, Stats> daily = new HashMap<>();
        db.query("select t.activity_day, " + MEASURES + FACTS + " where " + DATES + " group by t.activity_day", w.dates(),
                (ResultSet r) -> { daily.put(r.getObject(1, LocalDate.class), stats(r)); });
        List<Day> trend = w.start.datesUntil(w.today.plusDays(1)).map(date -> new Day(date,
                date.isBefore(w.epoch.toLocalDate()) ? null : daily.getOrDefault(date, Stats.ZERO))).toList();
        return new Overview(w.epoch, w.start, w.today, UsageLedger.ZONE.getId(), accounts[0], accounts[1], accounts[2],
                daily.getOrDefault(w.today, Stats.ZERO).activeUsers(), period, tracked, trend);
    }

    public Page<Row<Account>> users(int days, int page, int size, String search) {
        Window w = window(days);
        var params = pageParams(page, size);
        String term = clean(search);
        params.put("uid", numericId(term));
        params.put("like", "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        String source = " from sql_agent_users" + (term.isEmpty() ? "" : " where user_id=:uid or username like :like escape '!' or nickname like :like escape '!'");
        var items = readPage("user_id,username,nickname,user_role,create_time", source, "user_id desc", params,
                (r,n) -> new Account(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getObject(5,LocalDateTime.class)));
        return measured(Level.USER, w, page, size, total(source, params), items, days == 0);
    }

    public Page<Row<Session>> sessions(long uid, int days, int page, int size, String search) {
        Window w = window(days);
        var params = pageParams(page, size);
        params.put("uid", uid);
        String source = " from analytics_session where user_id=:uid" + idSearch(search, "session_id", params);
        var items = readPage("session_id,tracked_at,deleted_at,existing_session", source, "session_id desc", params,
                (r,n) -> new Session(r.getLong(1),r.getObject(2,LocalDateTime.class),r.getObject(3,LocalDateTime.class),r.getBoolean(4)));
        return measured(Level.SESSION, w, page, size, total(source, params), items, days == 0);
    }

    private static final String TURN_FIELDS = "turn_id, accepted_at, kb_mode, turn_state, stop_reason, kb_stop_reason, db_evidence_count, db_reuse_count";
    private static final RowMapper<Turn> TURN_MAPPER = (r,n) -> new Turn(r.getLong(1), r.getObject(2, LocalDateTime.class),
            r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getObject(7,Integer.class), r.getObject(8,Integer.class));

    public Page<Row<Turn>> turns(long uid, long sid, int days, int page, int size, String search) {
        Window w = window(days);
        var params = pageParams(page, size);
        params.putAll(w.dates()); params.put("uid", uid); params.put("sid", sid);
        String source = " from analytics_turn t where user_id=:uid and session_id=:sid and " + DATES + idSearch(search, "turn_id", params);
        var items = readPage(TURN_FIELDS, source, "turn_id desc", params, TURN_MAPPER);
        // A turn belongs to exactly one Shanghai day, including summaries and follow-up calls.
        return measured(Level.TURN, w, page, size, total(source, params), items, true);
    }

    public CallPage calls(long uid, long sid, long tid, int page, int size) {
        var params = pageParams(page, size);
        params.put("uid", uid); params.put("sid", sid); params.put("tid", tid);
        String source = " from analytics_call c join analytics_turn t on t.turn_id=c.turn_id where t.user_id=:uid and t.session_id=:sid and t.turn_id=:tid";
        var items = readPage("""
                c.call_id,c.provider,c.purpose,c.model_name,c.request_id,c.started_at,c.elapsed_ms,c.call_state,
                c.prompt_tokens,c.completion_tokens,c.total_tokens,c.cache_hit_tokens,c.cache_miss_tokens,c.fragment_count,c.usable_fragments,c.new_fragments
                """, source, "c.started_at,c.call_id", params, (r,n) -> new Call(r.getString(1),r.getString(2),r.getString(3),
                r.getString(4),r.getString(5),r.getObject(6,LocalDateTime.class),r.getObject(7,Long.class),r.getString(8),
                r.getObject(9,Long.class),r.getObject(10,Long.class),r.getObject(11,Long.class),r.getObject(12,Long.class),
                r.getObject(13,Long.class),r.getObject(14,Integer.class),r.getObject(15,Integer.class),r.getObject(16,Integer.class)));
        var turn = db.query("select " + TURN_FIELDS + " from analytics_turn where user_id=:uid and session_id=:sid and turn_id=:tid",
                params, TURN_MAPPER).stream().findFirst().orElse(null);
        return new CallPage(page, size, total(source, params), items, turn);
    }

    private <T extends Identified> Page<Row<T>> measured(Level level, Window w, int page, int size, long total, List<T> items, boolean same) {
        if (items.isEmpty()) return new Page<>(page, size, total, List.of());
        var ids = items.stream().map(Identified::id).toList();
        var period = grouped(level, ids, w);
        var tracked = same ? period : grouped(level, ids, null);
        return new Page<>(page, size, total, items.stream().map(i -> new Row<>(i,
                period.getOrDefault(i.id(), Stats.ZERO), tracked.getOrDefault(i.id(), Stats.ZERO))).toList());
    }
    private Map<Long, Stats> grouped(Level level, List<Long> ids, Window window) {
        var params = new HashMap<String,Object>(); params.put("ids", ids);
        if (window != null) params.putAll(window.dates());
        String key = level.column;
        String sql = "select " + key + ", " + MEASURES + FACTS + " where " + key + " in (:ids)" +
                (window == null ? "" : " and " + DATES) + " group by " + key;
        Map<Long,Stats> result = new HashMap<>();
        db.query(sql, params, (ResultSet r) -> { result.put(r.getLong(1), stats(r)); });
        return result;
    }
    private <T> List<T> readPage(String fields, String source, String order, Map<String,Object> params, RowMapper<T> mapper) {
        return db.query("select " + fields + source + " order by " + order + " limit :size offset :offset", params, mapper);
    }
    private long total(String source, Map<String,Object> params) { return db.queryForObject("select count(*)" + source, params, Long.class); }
    private static Map<String,Object> pageParams(int page, int size) {
        if (page < 1 || size < 1 || size > 50) throw invalid("页码从 1 开始，每页最多 50 条");
        var params = new HashMap<String,Object>(); params.put("offset", (page - 1L) * size); params.put("size", size);
        return params;
    }
    private static String idSearch(String search, String column, Map<String,Object> params) {
        String value = clean(search);
        if (value.isEmpty()) return "";
        params.put("id", numericId(value));
        return " and " + column + "=:id";
    }
    private static long numericId(String value) {
        try { return Long.parseLong(value); } catch (NumberFormatException ignored) { return -1L; }
    }
    private static String clean(String term) {
        if (term != null && term.length() > 80) throw invalid("搜索词最多 80 个字符");
        return term == null ? "" : term.trim();
    }
    private static ValidationException invalid(String message) { return new ValidationException(ErrorCode.REQUEST_VALIDATION_FAILED, message); }
}
