package com.trusttrace;

import com.trusttrace.api.ApiException;
import com.trusttrace.domain.TrustTraceService;
import com.trusttrace.domain.RecordRepository;
import com.trusttrace.domain.StoredRecord;
import com.trusttrace.domain.LegacyDataMigration;
import com.trusttrace.DemoSeeder;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:trusttrace-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","trusttrace.demo.tenant-id=7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01"})
@AutoConfigureMockMvc
@ActiveProfiles("local-demo")
class TrustTraceIntegrationTest {
    @Autowired TrustTraceService service;
    @Autowired RecordRepository records;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired LegacyDataMigration migration;
    @Autowired DemoSeeder seeder;
    final UUID tenant=UUID.fromString("7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01");
    final UUID other=UUID.fromString("1e6d6b31-92c8-3cba-88b4-1c380a94c824");

    @Test void tenantQueriesHideForeignRecords(){
        Map<String,Object> a=service.create(tenant,"test-agent-"+UUID.randomUUID(),"idem-agent-"+UUID.randomUUID(),"AGENT","tenant-check-"+UUID.randomUUID(),Map.of("agentKey","tenant-check"));
        assertThrows(ApiException.class,()->service.get(other,(UUID)a.get("id")));
    }

    @Test void healthAndAgentRegistrationApiRespond(){
        try {
            mvc.perform(get("/api/v1/health/live")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
            mvc.perform(post("/api/v1/agents").header("Idempotency-Key","api-agent-"+UUID.randomUUID()).header("X-Demo-Identity","demo-operator")
                    .contentType("application/json").content("{\"agentKey\":\"api-agent-"+UUID.randomUUID()+"\",\"name\":\"API Agent\",\"version\":\"1.0\",\"tenantId\":\""+other+"\",\"manifest\":{}}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.tenantId").value(tenant.toString()));
            mvc.perform(get("/api/v1/agents").header("X-Demo-Identity","unlisted-tenant"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_IDENTITY_NOT_ALLOWED"));
        } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test void policyDeniesProtectedKnowledgeAndRequiresRestartApproval(){
        UUID agent=agent("policy-agent-"+UUID.randomUUID());UUID docTool=tool("knowledge.search","LOW");UUID restart=tool("service.restart","HIGH");UUID trace=trace(agent);
        Map<String,Object> denied=service.decide(tenant,"idem-policy-doc-"+UUID.randomUUID(),decision(trace,agent,docTool,"user-1",Map.of("documentId","finance-budget"),Map.of()));
        assertEquals("DENY",denied.get("action"));
        Map<String,Object> pending=service.decide(tenant,"idem-policy-prod-"+UUID.randomUUID(),decision(trace,agent,restart,"user-1",Map.of("environment","prod"),Map.of("environment","PRODUCTION")));
        assertEquals("REQUIRE_APPROVAL",pending.get("action"));assertNotNull(pending.get("approvalId"));
    }

    @Test void deterministicPolicyCoversExpenseSelfApprovalAndLowRiskAllow(){
        UUID agent=agent("business-policy-agent-"+UUID.randomUUID());UUID expense=tool("expense.approve","MEDIUM");UUID lookup=tool("ticket.lookup","LOW");UUID trace=trace(agent);
        Map<String,Object> selfApproved=service.decide(tenant,"idem-self-expense-"+UUID.randomUUID(),decision(trace,agent,expense,"user-self",Map.of("applicant","user-self","expenseId","EXP-9"),Map.of()));
        assertEquals("DENY",selfApproved.get("action"));assertTrue(((List<String>)selfApproved.get("reasons")).getFirst().contains("separation of duties"));
        Map<String,Object> allowed=service.decide(tenant,"idem-low-risk-"+UUID.randomUUID(),decision(trace,agent,lookup,"user-requester",Map.of("ticketId","T-9"),Map.of()));
        assertEquals("ALLOW",allowed.get("action"));
    }

    @Test void localDemoCorsAllowsConfiguredPreflightAndProblemResponsesKeepCorsHeaders()throws Exception{
        mvc.perform(options("/api/v1/governance/decisions").header(HttpHeaders.ORIGIN,"http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD,"POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS,"authorization,content-type,idempotency-key,x-tenant-id"))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,"http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,org.hamcrest.Matchers.containsString("x-tenant-id")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,org.hamcrest.Matchers.containsString("authorization")));
        mvc.perform(options("/api/v1/agents").header(HttpHeaders.ORIGIN,"https://attacker.example").header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD,"GET"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mvc.perform(get("/api/v1/traces/not-a-uuid/timeline").header(HttpHeaders.ORIGIN,"http://localhost:5173").header("X-Demo-Identity","demo-operator"))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,"http://localhost:5173"));
    }

    @Test void approvalRejectsRequesterAndRequiresReasonBindingAndPendingStatus(){
        UUID agent=agent("approval-agent-"+UUID.randomUUID());UUID tool=tool("service.restart","HIGH");UUID trace=trace(agent);
        Map<String,Object> d=service.decide(tenant,"idem-decision-"+UUID.randomUUID(),decision(trace,agent,tool,"requester",Map.of("environment","prod"),Map.of("environment","PRODUCTION")));
        UUID approval=(UUID)d.get("approvalId");
        assertThrows(ApiException.class,()->service.approve(tenant,approval,"requester","idem-self-approval-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","self")));
        assertThrows(ApiException.class,()->service.approve(tenant,approval,"reviewer","idem-binding-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","wrong target","requestBinding","sha256:changed")));
        Map<String,Object> first=service.approve(tenant,approval,"reviewer","idem-approve-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","Reviewed"));
        assertEquals("PENDING",first.get("status"));assertEquals(List.of("reviewer"),first.get("approvedBy"));assertFalse(first.containsKey("executionStatus"));
        assertThrows(ApiException.class,()->service.approve(tenant,approval,"reviewer","idem-repeat-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","repeat")));
        Map<String,Object> done=service.approve(tenant,approval,"reviewer-2","idem-approve-2-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","Second review"));
        assertEquals("APPROVED",done.get("status"));assertEquals("SIMULATED",done.get("executionStatus"));
        assertThrows(ApiException.class,()->service.approve(tenant,approval,"reviewer","idem-approve-again-"+UUID.randomUUID(),Map.of("decision","REJECTED","reason","again")));
    }

    @Test void expiredApprovalTransitionsToExpired(){
        UUID agent=agent("expiry-agent-"+UUID.randomUUID());UUID tool=tool("service.restart","HIGH");UUID trace=trace(agent);
        Map<String,Object> d=service.decide(tenant,"idem-expiry-"+UUID.randomUUID(),decision(trace,agent,tool,"requester",Map.of("environment","prod"),Map.of("environment","PRODUCTION")));
        UUID approval=(UUID)d.get("approvalId");StoredRecord row=records.findByTenantIdAndKindAndExternalId(tenant,"APPROVAL",approval.toString()).orElseThrow();
        try { Map<String,Object> payload=mapper.readValue(row.payload,new com.fasterxml.jackson.core.type.TypeReference<>(){});payload.put("expiresAt",Instant.now().minusSeconds(60).toString());row.payload=mapper.writeValueAsString(payload);records.saveAndFlush(row); }
        catch(Exception e){throw new AssertionError(e);}
        Map<String,Object> expired=service.approve(tenant,approval,"reviewer","idem-expired-"+UUID.randomUUID(),Map.of("decision","APPROVED","reason","late"));
        assertEquals("EXPIRED",expired.get("status"));
    }

    @Test void evidenceChainVerifiesAndHasHashes(){
        UUID agent=agent("evidence-agent-"+UUID.randomUUID());UUID trace=trace(agent);
        Map<String,Object> result=service.verify(tenant,trace,null,null);
        assertEquals(true,result.get("valid"));assertEquals(1,result.get("checkedEvents"));assertNotNull(result.get("lastHash"));
        Map<String,Object> first=mapper.convertValue(service.timeline(tenant,trace,0,10,null).get("items"),new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){}).getFirst();
        assertEquals("",first.get("previousHash"));assertTrue(Objects.toString(first.get("payloadHash")).matches("sha256:[a-f0-9]{64}"));assertTrue(Objects.toString(first.get("eventHash")).matches("sha256:[a-f0-9]{64}"));
    }

    @Test void recordsUseInternalIdsAndTenantTypeExternalUniqueness(){
        UUID sharedExternal=UUID.randomUUID();StoredRecord first=records.saveAndFlush(new StoredRecord(tenant,"AGENT",sharedExternal.toString(),"agent-key-"+sharedExternal,"{}",Instant.now()));
        StoredRecord otherType=records.saveAndFlush(new StoredRecord(tenant,"TOOL",sharedExternal.toString(),"tool-key-"+sharedExternal,"{}",Instant.now()));
        StoredRecord otherTenant=records.saveAndFlush(new StoredRecord(other,"AGENT",sharedExternal.toString(),"agent-key-foreign-"+sharedExternal,"{}",Instant.now()));
        assertNotEquals(sharedExternal,first.id);assertNotEquals(first.id,otherType.id);assertNotEquals(first.id,otherTenant.id);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->records.saveAndFlush(new StoredRecord(tenant,"AGENT",sharedExternal.toString(),"duplicate-"+sharedExternal,"{}",Instant.now())));
        assertEquals("{}",records.findByTenantIdAndKindAndExternalId(tenant,"AGENT",sharedExternal.toString()).orElseThrow().payload);
        assertEquals(1,records.findByTenantIdAndKindAndExternalId(tenant,"TOOL",sharedExternal.toString()).stream().count());
    }

    @Test void evidenceTamperGapAndEmptyRangeAreInvalid(){
        UUID agent=agent("tamper-agent-"+UUID.randomUUID());UUID trace=trace(agent);UUID lowTool=tool("ticket.lookup","LOW");
        Map<String,Object> empty=service.verify(tenant,trace,9,12);assertEquals(false,empty.get("valid"));
        service.decide(tenant,"idem-add-event-"+UUID.randomUUID(),decision(trace,agent,lowTool,"user-1",Map.of("ticketId","T-1"),Map.of()));
        StoredRecord second=records.findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(tenant,"EVIDENCE",trace+":").get(1);records.delete(second);records.flush();
        assertEquals(false,service.verify(tenant,trace,null,null).get("valid"));
        UUID freshTrace=trace(agent);
        StoredRecord row=records.findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(tenant,"EVIDENCE",freshTrace+":").getFirst();
        try{Map<String,Object> e=mapper.readValue(row.payload,new com.fasterxml.jackson.core.type.TypeReference<>(){});((Map<String,Object>)e.get("summary")).put("tampered",true);row.payload=mapper.writeValueAsString(e);records.saveAndFlush(row);}
        catch(Exception e){throw new AssertionError(e);}
        assertEquals(false,service.verify(tenant,freshTrace,null,null).get("valid"));
    }

    @Test void concurrentEvidenceAppendsRemainContinuous(){
        UUID agent=agent("concurrent-agent-"+UUID.randomUUID());UUID tool=tool("service.restart","HIGH");UUID trace=trace(agent);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(4);
        try{
            List<java.util.concurrent.Future<Map<String,Object>>> results=new ArrayList<>();
            for(int i=0;i<4;i++){final int n=i;results.add(executor.submit(()->service.decide(tenant,"idem-concurrent-"+UUID.randomUUID(),decision(trace,agent,tool,"requester-"+n,Map.of("environment","prod"),Map.of("environment","PRODUCTION")))));}
            for(var result:results)assertEquals("REQUIRE_APPROVAL",result.get().get("action"));
        }catch(Exception e){throw new AssertionError(e);}finally{executor.shutdownNow();}
        assertEquals(true,service.verify(tenant,trace,null,null).get("valid"));
    }

    @Test void crossTraceSpanIdCollisionIsRejectedWithoutReplacingOwner(){
        UUID agent=agent("span-collision-agent-"+UUID.randomUUID());UUID shared=UUID.randomUUID();UUID firstSession=session(agent);UUID firstTrace=UUID.randomUUID();
        service.ingest(tenant,firstSession,"idem-span-first-"+UUID.randomUUID(),traceBody(firstTrace,shared));
        UUID secondSession=session(agent);UUID secondTrace=UUID.randomUUID();
        assertThrows(ApiException.class,()->service.ingest(tenant,secondSession,"idem-span-second-"+UUID.randomUUID(),traceBody(secondTrace,shared)));
        assertEquals(firstTrace.toString(),records.findByTenantIdAndKindAndExternalId(tenant,"SPAN",shared.toString()).orElseThrow().key.split(":")[0]);
        assertThrows(ApiException.class,()->service.get(other,firstTrace,"TRACE"));
    }

    @Test void legacyRecordsMigrateToFreshInternalIdsWithoutLoss(){
        jdbc.execute("create table domain_records (id uuid primary key, tenant_id uuid not null, kind varchar(40) not null, record_key varchar(240), payload clob not null, created_at timestamp not null, version bigint not null)");
        UUID external=UUID.randomUUID(),legacyId=UUID.randomUUID();String key="legacy-"+external;Instant created=Instant.now();
        jdbc.update("insert into domain_records (id,tenant_id,kind,record_key,payload,created_at,version) values (?,?,?,?,?,?,?)",legacyId,tenant,"AGENT",key,"{\"id\":\""+external+"\",\"tenantId\":\""+tenant+"\",\"agentKey\":\"legacy\"}",java.sql.Timestamp.from(created),0L);
        UUID legacyTrace=UUID.randomUUID(),legacySpan=UUID.randomUUID(),legacyEvent=UUID.randomUUID();
        jdbc.update("insert into domain_records (id,tenant_id,kind,record_key,payload,created_at,version) values (?,?,?,?,?,?,?)",UUID.randomUUID(),tenant,"TRACE",legacyTrace.toString(),"{\"id\":\""+legacyTrace+"\",\"traceId\":\""+legacyTrace+"\"}",java.sql.Timestamp.from(created),0L);
        jdbc.update("insert into domain_records (id,tenant_id,kind,record_key,payload,created_at,version) values (?,?,?,?,?,?,?)",UUID.randomUUID(),tenant,"EVIDENCE",legacyTrace.toString(),"{\"id\":\""+legacyEvent+"\",\"traceId\":\""+legacyTrace+"\",\"sequenceNo\":1,\"eventType\":\"SPAN_RECORDED\",\"previousHash\":\""+"0".repeat(64)+"\",\"payloadHash\":\"old\",\"eventHash\":\"old\",\"summary\":{\"spanId\":\""+legacySpan+"\"}}",java.sql.Timestamp.from(created),0L);
        try{migration.run(null);}catch(Exception e){throw new AssertionError(e);}
        StoredRecord migrated=records.findByTenantIdAndKindAndExternalId(tenant,"AGENT",external.toString()).orElseThrow();
        assertNotEquals(legacyId,migrated.id);assertEquals(key,migrated.key);assertEquals("legacy",service.get(tenant,external,"AGENT").get("agentKey"));
        assertEquals(true,service.verify(tenant,legacyTrace,null,null).get("valid"));
        int recordsBeforeSecondMigration=records.findAll().size();migration.run(new DefaultApplicationArguments());
        assertEquals(recordsBeforeSecondMigration,records.findAll().size());assertEquals(true,service.verify(tenant,legacyTrace,null,null).get("valid"));
        StoredRecord evidence=records.findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(tenant,"EVIDENCE",legacyTrace+":").getFirst();
        try{Map<String,Object> event=mapper.readValue(evidence.payload,new com.fasterxml.jackson.core.type.TypeReference<>(){});((Map<String,Object>)event.get("summary")).put("changedAfterMigration",true);evidence.payload=mapper.writeValueAsString(event);records.saveAndFlush(evidence);migration.run(null);}
        catch(Exception e){throw new AssertionError(e);}
        assertEquals(false,service.verify(tenant,legacyTrace,null,null).get("valid"));
    }

    @Test void defaultSeedHasFourToolsAndAllFourDeterministicActions(){
        try{seeder.run(new DefaultApplicationArguments("--seed-demo"));}catch(Exception e){throw new AssertionError(e);}
        Map<String,Object> agents=service.list(tenant,"AGENT","status",null,0,50);UUID agentId=UUID.fromString(Objects.toString(((List<?>)agents.get("items")).getFirst() instanceof Map<?,?> item?item.get("id"):null));
        Map<String,Object> tools=service.list(tenant,"TOOL",null,null,0,50);Map<String,UUID> toolIds=new HashMap<>();
        for(Object item:(List<?>)tools.get("items")){Map<?,?> tool=(Map<?,?>)item;toolIds.put(Objects.toString(tool.get("toolKey")),UUID.fromString(Objects.toString(tool.get("id"))));}
        assertTrue(toolIds.keySet().containsAll(Set.of("ticket.lookup","knowledge.search","expense.approve","service.restart")));
        UUID trace=trace(agentId);
        assertEquals("ALLOW",service.decide(tenant,"seed-policy-low-"+UUID.randomUUID(),decision(trace,agentId,toolIds.get("ticket.lookup"),"demo-operator",Map.of("ticketId","T-1"),Map.of())).get("action"));
        assertEquals("DENY",service.decide(tenant,"seed-policy-knowledge-"+UUID.randomUUID(),decision(trace,agentId,toolIds.get("knowledge.search"),"demo-operator",Map.of("documentId","finance-budget"),Map.of())).get("action"));
        assertEquals("DENY",service.decide(tenant,"seed-policy-expense-"+UUID.randomUUID(),decision(trace,agentId,toolIds.get("expense.approve"),"demo-operator",Map.of("applicant","demo-operator","expenseId","EXP-1"),Map.of())).get("action"));
        assertEquals("REQUIRE_APPROVAL",service.decide(tenant,"seed-policy-restart-"+UUID.randomUUID(),decision(trace,agentId,toolIds.get("service.restart"),"demo-operator",Map.of("environment","prod"),Map.of("environment","PRODUCTION"))).get("action"));
    }

    private UUID agent(String key){return (UUID)service.create(tenant,"agent-"+UUID.randomUUID(),"idem-agent-"+UUID.randomUUID(),"AGENT",key,Map.of("agentKey",key,"name",key,"version","1.0" )).get("id");}
    private UUID tool(String key,String risk){return (UUID)service.create(tenant,"tool-"+UUID.randomUUID(),"idem-tool-"+UUID.randomUUID(),"TOOL",key+UUID.randomUUID(),Map.of("toolKey",key,"riskLevel",risk,"name",key)).get("id");}
    private UUID trace(UUID agent){UUID session=session(agent);UUID span=UUID.randomUUID(),trace=UUID.randomUUID();service.ingest(tenant,session,"idem-trace-"+UUID.randomUUID(),traceBody(trace,span));return trace;}
    private UUID session(UUID agent){Map<String,Object>s=service.createSession(tenant,"idem-session-"+UUID.randomUUID(),Map.of("sessionKey","session-"+UUID.randomUUID(),"agentId",agent,"subject","user-1"));return UUID.fromString(Objects.toString(s.get("id")));}
    private Map<String,Object> traceBody(UUID trace,UUID span){return Map.of("traceId",trace,"rootSpanId",span,"spans",List.of(Map.of("spanId",span,"kind","AGENT","name","run","sequenceNo",1,"startAt",Instant.now().toString(),"status","OK","attributes",Map.of())));}
    private Map<String,Object> decision(UUID trace,UUID agent,UUID tool,String subject,Map<String,Object> input,Map<String,Object> context){return Map.of("traceId",trace,"spanId",UUID.randomUUID(),"agentId",agent,"toolId",tool,"input",input,"requestedBy",subject,"context",context);}
}
