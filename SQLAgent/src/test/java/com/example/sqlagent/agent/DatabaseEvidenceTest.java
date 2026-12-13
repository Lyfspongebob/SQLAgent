package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.tool.*;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;

import java.sql.SQLTimeoutException;
import java.sql.SQLInvalidAuthorizationSpecException;
import java.util.*;
import static com.example.sqlagent.agent.DatabaseEvidence.*;
import static org.assertj.core.api.Assertions.*;

class DatabaseEvidenceTest {
    final ObjectMapper json = new ObjectMapper();
    final AgentToolContext owner = ctx(1, 2, 3, 4);
    final DatabaseEvidence db = new DatabaseEvidence(json, owner);
    final AgentTokenEstimator estimator = new AgentTokenEstimator(new AgentContextProperties());
    final DatabaseEvidencePacker packer = new DatabaseEvidencePacker(estimator);
    final Key query = new Key(SQL, "SELECT v FROM demo");

    AgentToolContext ctx(long user, long session, long turn, long datasource) {
        return new AgentToolContext(user,session,turn,datasource,new AgentExecutionState());
    }
    AgentObservation obs(long n) { var o = new AgentObservation(); o.setId(n); return o; }
    AgentToolResult data(Map<String,?> payload) { return AgentToolResult.success(json.valueToTree(payload).toString(),"采集",""); }
    AgentToolResult queryRows(int count, int rowLimit) {
        var rows=new ArrayList<Map<String,Object>>();
        for (int i=0;i<count;i++) rows.add(Map.of("v",i));
        return data(Map.of("sql",query.argument(),"columns",List.of("v"),"rows",rows,"rows_fetched",count,
                "rows_captured",count,"model_row_limit",rowLimit,"source_truncated",false));
    }

    @Test void retrievalHasNoBareIdLookupAcrossRunsOwnersSessionsTurnsOrDataSources() {
        db.record(query,false,obs(49),queryRows(1,10));
        var args=json.createObjectNode().put("observation_id",49);
        for (var other : List.of(ctx(10,2,3,4), ctx(1,20,3,4), ctx(1,2,30,4), ctx(1,2,3,40)))
            assertThat(db.read(other,args).success()).isFalse();
        assertThat(new DatabaseEvidence(json,owner).read(owner,args).success()).isFalse();
        assertThat(db.read(owner,args).stepStatus()).isEqualTo("reused");
        assertThat(db.read(owner,args.put("observation_id",50)).success()).isFalse();
        assertThat(db.read(owner,args.put("observation_id",49).put("offset",2)).success()).isFalse();
    }

    @Test void deniedReadsAreNeverRetriedButATransientFailureCanBeRetriedOnce() {
        var denied=AgentToolResult.databaseFailure("denied","权限拒绝",new SQLInvalidAuthorizationSpecException("denied","28000"));
        db.record(query,false,obs(1),denied);
        assertThat(db.before(query,true).success()).isFalse();
        assertThat(db.before(query,false).detail()).contains("denied");
        var key=new Key(SCHEMA,"");
        var transientError=AgentToolResult.databaseFailure("timeout","读取失败",new RuntimeException(new SQLTimeoutException("timeout")));
        db.record(key,false,obs(2),transientError);
        assertThat(db.before(key,false)).isNull();
        db.record(key,false,obs(3),transientError);
        assertThat(db.before(key,true).consumedBudget()).isFalse();
        assertThat(db.size()).isZero();
    }

    @Test void refreshNeverOverwritesAnOlderExecutionAndOnlyRunsOnceAfterSuccess() {
        db.record(query,false,obs(49),queryRows(2,50));
        assertThat(db.before(query,false).evidenceView().sourceId()).isEqualTo(49);
        assertThat(db.before(query,true)).isNull();
        db.record(query,true,obs(50),queryRows(3,50));
        assertThat(db.before(query,true).evidenceView().sourceId()).isEqualTo(50);
        assertThat(db.before(query,false).consumedBudget()).isFalse();
        assertThat(packer.pack(db,1000,"")).hasSize(2);
        db.record(query,false,obs(51),db.before(query,false));
        assertThat(db.source(51L)).isNull(); // replay observations never become original receipts
        assertThat(db.reuses()).isOne();
    }

    @Test void modelRowLimitDoesNotDestroyAlreadyFetchedRowsAndTinyBudgetsHaveExplicitOmissions() throws Exception {
        db.record(query,false,obs(49),queryRows(10,3));
        var slice=json.readTree(packer.pack(db,1000,"").values().iterator().next());
        assertThat(slice.path("context_omitted").asBoolean()).isTrue();
        assertThat(slice.path("result").path("rows_captured").asInt()).isEqualTo(10);
        assertThat(slice.path("result").path("rows").size()).isEqualTo(3);
        var page=db.read(owner,json.createObjectNode().put("observation_id",49).put("offset",7).put("limit",2));
        db.record(null,false,obs(50),page);
        var next=json.readTree(packer.pack(db,1000,"").get(page.evidenceView())).path("result");
        assertThat(next.path("rows").toString()).isEqualTo("[{\"v\":7},{\"v\":8}]");
        assertThat(next.path("sql").asText()).isEqualTo(query.argument());
        var marker=json.readTree(packer.pack(db,5,"").values().iterator().next());
        assertThat(marker.path("source_observation_id").asLong()).isEqualTo(49);
        assertThat(marker.path("omitted").asText()).isEqualTo("context_budget");
        assertThat(marker.has("result")).isFalse();
    }

    @Test void schemaPackingPrioritizesRelevantWholeIdentifiersAndOnlyReusesFullyCapturedTables() throws Exception {
        var tables=new ArrayList<Map<String,Object>>();
        for(int n=0;n<12;n++) tables.add(Map.of("name", "table_"+n, "type", "TABLE", "columns_truncated",n==0,
                "columns",List.of(Map.of("name","intact_field_"+n,"type","INTEGER","nullable",false,"size",32))));
        db.record(new Key(SCHEMA,""),false,obs(51),data(Map.of("database","shop","scope_table","all","tables",tables,"source_truncated",true)));
        var projected=json.readTree(packer.pack(db,220,"请解释 table_9").values().iterator().next()).path("result");
        assertThat(projected.path("tables_captured").asInt()).isEqualTo(12);
        assertThat(projected.path("tables").get(0).path("name").asText()).isEqualTo("table_9");
        assertThat(projected.path("tables").get(0).path("columns").get(0).path("name").asText()).isEqualTo("intact_field_9");
        assertThat(db.before(new Key(SCHEMA,"table_9"),false).stepStatus()).isEqualTo("reused");
        assertThat(db.before(new Key(SCHEMA,"table_0"),false)).isNull();
        assertThat(db.before(new Key(SCHEMA,"missing"),false)).isNull();
    }

    @Test void keyUsesDecodedSqlNotRegexStrippingCommentsOrSpaces() {
        var a=json.createObjectNode().put("sql", "SELECT 'a  /*b*/ c'");
        assertThat(DatabaseEvidence.key(SQL,a)).isEqualTo(DatabaseEvidence.key(SQL,a.deepCopy().put("refresh",true)));
        assertThat(DatabaseEvidence.key(SQL,a)).isNotEqualTo(DatabaseEvidence.key(SQL,a.deepCopy().put("sql","SELECT 'a c'")));
        assertThat(DatabaseEvidence.key(SQL,a.deepCopy().put("refresh","true"))).isNull();
        assertThat(DatabaseEvidence.key(SCHEMA,json.createObjectNode().put("unknown",42))).isNull();
    }
}
