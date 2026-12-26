package com.trusttrace;

import com.trusttrace.domain.TrustTraceService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="true")
public class DemoSeeder implements ApplicationRunner {
    private final TrustTraceService service;
    public DemoSeeder(TrustTraceService service){this.service=service;}
    @Override public void run(ApplicationArguments args){
        if(!args.containsOption("seed-demo"))return;
        UUID tenant=UUID.fromString("7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01");
        Map<String,Object> agent=service.create(tenant,"POST:/api/v1/agents","seed-agent-2026-12","AGENT","support-agent",Map.of("agentKey","support-agent","name","Support Agent","version","1.0.0","description","Local deterministic support workflow","manifest",Map.of("capabilities",List.of("retrieval","tool_call"))));
        service.create(tenant,"POST:/api/v1/tools","seed-lookup-2026-12","TOOL","ticket.lookup",Map.of("toolKey","ticket.lookup","name","Ticket lookup","version","1.0.0","riskLevel","LOW","inputSchema",Map.of("type","object","required",List.of("ticketId")),"outputSchema",Map.of("type","object")));
        service.create(tenant,"POST:/api/v1/tools","seed-knowledge-2026-12","TOOL","knowledge.search",Map.of("toolKey","knowledge.search","name","Knowledge search","version","1.0.0","riskLevel","LOW","inputSchema",Map.of("type","object","required",List.of("documentId")),"outputSchema",Map.of("type","object")));
        service.create(tenant,"POST:/api/v1/tools","seed-expense-2026-12","TOOL","expense.approve",Map.of("toolKey","expense.approve","name","Expense approval","version","1.0.0","riskLevel","MEDIUM","inputSchema",Map.of("type","object","required",List.of("applicant","expenseId")),"outputSchema",Map.of("type","object")));
        service.create(tenant,"POST:/api/v1/tools","seed-restart-2026-12","TOOL","service.restart",Map.of("toolKey","service.restart","name","Service restart","version","1.0.0","riskLevel","HIGH","inputSchema",Map.of("type","object"),"outputSchema",Map.of("type","object")));
        UUID agentId=UUID.fromString(Objects.toString(agent.get("id")));
        service.createSession(tenant,"seed-session-2026-12",Map.of("sessionKey","demo-session-1","agentId",agentId,"subject","user-42","metadata",Map.of("scenario","it-operations")));
    }
}
