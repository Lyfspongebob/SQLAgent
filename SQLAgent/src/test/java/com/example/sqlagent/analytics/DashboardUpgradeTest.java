package com.example.sqlagent.analytics;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercise the shipped SQL itself (not just Hibernate's generated test schema). */
class DashboardUpgradeTest {
    @Test void upgradePreservesExistingChatWithoutInventingHistoricalUsage() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:dashboard_upgrade;MODE=MySQL;DATABASE_TO_LOWER=TRUE");
             var sql = connection.createStatement()) {
            sql.execute("create table chat_sessions (id bigint primary key, title varchar(200))");
            sql.execute("create table chat_messages (id bigint primary key, content text)");
            sql.execute("insert into chat_sessions values (1,'existing')");
            sql.execute("insert into chat_messages values (1,'existing chat')");
            ScriptUtils.executeSqlScript(connection, new FileSystemResource("docs/sql/2026-12-13-usage-dashboard.sql"));
            try (var session = sql.executeQuery("select title, knowledge_base_disabled from chat_sessions where id=1")) {
                assertThat(session.next()).isTrue(); assertThat(session.getString(1)).isEqualTo("existing");
                assertThat(session.getBoolean(2)).isFalse(); assertThat(session.wasNull()).isFalse();
            }
            try (var message = sql.executeQuery("select content, knowledge_status, knowledge_fragments from chat_messages where id=1")) {
                assertThat(message.next()).isTrue(); assertThat(message.getString(1)).isEqualTo("existing chat");
                assertThat(message.getObject(2)).isNull(); assertThat(message.getObject(3)).isNull();
            }
            for (String table : new String[]{"analytics_session","analytics_turn","analytics_call","analytics_epoch"}) {
                try (var count = sql.executeQuery("select count(*) from " + table)) {
                    assertThat(count.next()).isTrue(); assertThat(count.getLong(1)).isZero();
                }
            }
            sql.execute("insert into analytics_turn(turn_id,session_id,user_id,accepted_at,activity_day,kb_mode,turn_state) "
                    + "values (8,1,1,current_timestamp,current_date,'AUTO','COMPLETED')");
            sql.execute("insert into analytics_call(call_id,turn_id,provider,purpose,started_at,call_state,total_tokens) "
                    + "values ('old-call',8,'DEEPSEEK','AGENT',current_timestamp,'OK',17)");
            sql.execute("insert into analytics_call(call_id,turn_id,provider,purpose,started_at,call_state,fragment_count,usable_fragments) "
                    + "values ('old-search',8,'ZHIPU','RETRIEVAL',current_timestamp,'HIT',5,4)");
            ScriptUtils.executeSqlScript(connection, new FileSystemResource("docs/sql/2026-12-13-agent-retrieval-diagnostics.sql"));
            try (var old = sql.executeQuery("select stop_reason,kb_stop_reason,turn_state from analytics_turn where turn_id=8")) {
                assertThat(old.next()).isTrue(); assertThat(old.getObject(1)).isNull(); assertThat(old.getObject(2)).isNull();
                assertThat(old.getString(3)).isEqualTo("COMPLETED");
            }
            try (var old = sql.executeQuery("select purpose,total_tokens from analytics_call where call_id='old-call'")) {
                assertThat(old.next()).isTrue(); assertThat(old.getString(1)).isEqualTo("AGENT"); assertThat(old.getLong(2)).isEqualTo(17);
            }
            try (var old = sql.executeQuery("select new_fragments,fragment_count,usable_fragments from analytics_call where call_id='old-search'")) {
                assertThat(old.next()).isTrue(); assertThat(old.getObject(1)).isNull();
                assertThat(old.getInt(2)).isEqualTo(5); assertThat(old.getInt(3)).isEqualTo(4);
            }
        }
    }
}
