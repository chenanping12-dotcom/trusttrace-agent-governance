package com.trusttrace.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.trusttrace.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@Service
public class TrustTraceService {
    private final RecordRepository records;
    private final IdempotencyRepository idempotency;
    private final ObjectMapper mapper;
    private final PolicyEngine policyEngine;
    private final ToolExecutionAdapter executionAdapter;
    private final EvidenceAppendLockRepository appendLocks;
    private final int productionApprovalCount;
    private static final Duration APPROVAL_TTL = Duration.ofHours(24);

    public TrustTraceService(RecordRepository records, IdempotencyRepository idempotency, ObjectMapper mapper, PolicyEngine policyEngine,
                             ToolExecutionAdapter executionAdapter,EvidenceAppendLockRepository appendLocks,@Value("${trusttrace.approval.production-required:2}")int productionApprovalCount) {
        this.records = records; this.idempotency = idempotency;
        this.policyEngine = policyEngine;
        this.executionAdapter=executionAdapter;
        this.appendLocks=appendLocks;
        this.productionApprovalCount=Math.max(1,productionApprovalCount);
        this.mapper = mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    @Transactional
    public Map<String,Object> create(UUID tenant, String route, String idemKey, String kind, String key, Map<String,Object> body) {
        UUID prior = idempotentResource(tenant, route, idemKey, body);
        if (prior != null) return get(tenant, prior, kind);
        if (!records.findByTenantIdAndKindAndKey(tenant, kind, key).isEmpty()) throw ApiException.conflict("Resource key already exists");
        UUID id = UUID.randomUUID(); Instant now = Instant.now();
        Map<String,Object> payload = new LinkedHashMap<>(body);
        payload.put("id", id); payload.put("tenantId", tenant); payload.put("createdAt", now); payload.put("updatedAt", now);
        if (kind.equals("AGENT")) payload.putIfAbsent("status", "ACTIVE");
        if (kind.equals("AGENT") || kind.equals("TOOL")) payload.putIfAbsent("contentHash", "sha256:" + hash(json(body)));
        records.save(new StoredRecord(tenant, kind, id.toString(), key, json(payload), now)); saveIdempotency(tenant, route, idemKey, body, id);
        return payload;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> get(UUID tenant, UUID id) {
        List<StoredRecord> matches=records.findByTenantIdAndExternalId(tenant,id.toString());
        if(matches.size()>1)throw ApiException.conflict("External id is ambiguous across record types");
        StoredRecord row=matches.stream().findFirst().orElseThrow(ApiException::notFound);
        return parse(row.payload);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> get(UUID tenant,UUID id,String kind){return parse(findKind(tenant,id,kind).payload);}

    @Transactional(readOnly = true)
    public Map<String,Object> list(UUID tenant, String kind, String filterKey, String filterValue, int page, int size) {
        List<StoredRecord> found = records.findByTenantIdAndKindOrderByCreatedAtDesc(tenant, kind).stream()
                .filter(r -> filterValue == null || Objects.equals(parse(r.payload).get(filterKey), filterValue)).toList();
        int from = Math.min(page * size, found.size()), to = Math.min(from + size, found.size());
        return page(found.subList(from, to).stream().map(r -> parse(r.payload)).toList(), page, size, found.size());
    }

    @Transactional
    public Map<String,Object> createSession(UUID tenant, String idemKey, Map<String,Object> body) {
        UUID prior = idempotentResource(tenant, "POST:/api/v1/sessions", idemKey, body);
        if (prior != null) return get(tenant, prior, "SESSION");
        UUID agentId = UUID.fromString(Objects.toString(body.get("agentId"), "")); requireKind(tenant, agentId, "AGENT");
        String key = Objects.toString(body.get("sessionKey"), "");
        if (!records.findByTenantIdAndKindAndKey(tenant, "SESSION", key).isEmpty()) throw ApiException.conflict("sessionKey already exists");
        UUID id = UUID.randomUUID(); Instant now = Instant.now();
        Map<String,Object> data = new LinkedHashMap<>(body); data.putAll(Map.of("id",id,"tenantId",tenant,"status","OPEN","startedAt",now,"createdAt",now,"updatedAt",now));
        records.save(new StoredRecord(tenant,"SESSION",id.toString(),key,json(data),now)); saveIdempotency(tenant,"POST:/api/v1/sessions",idemKey,body,id); return data;
    }

    @Transactional
    public Map<String,Object> ingest(UUID tenant, UUID sessionId, String idemKey, Map<String,Object> body) {
        UUID prior = idempotentResource(tenant,"POST:/api/v1/sessions/"+sessionId+"/traces",idemKey,body);
        if (prior != null) return Map.of("traceId",prior,"acceptedSpanCount", ((List<?>)get(tenant,prior,"TRACE").get("spans")).size(),"status","DUPLICATE");
        StoredRecord sessionRow = findKind(tenant,sessionId,"SESSION"); Map<String,Object> session = parse(sessionRow.payload);
        UUID traceId = UUID.fromString(Objects.toString(body.get("traceId"),""));
        if (records.findByTenantIdAndKindAndExternalId(tenant,"TRACE",traceId.toString()).isPresent()) throw ApiException.conflict("Trace already exists");
        List<Map<String,Object>> spans = castList(body.get("spans"));
        if (spans.isEmpty() || spans.size() > 1000) throw new IllegalArgumentException("spans must contain 1 to 1000 entries");
        Set<String> ids = new HashSet<>(); Set<Integer> sequences = new HashSet<>();
        for (Map<String,Object> span : spans) {
            String spanId = Objects.toString(span.get("spanId"),"");
            if (!ids.add(spanId) || !sequences.add(((Number)span.get("sequenceNo")).intValue()) || records.findByTenantIdAndKindAndExternalId(tenant,"SPAN",spanId).isPresent()) throw ApiException.conflict("Span ids and sequence numbers must be unique within the tenant");
        }
        Instant now = Instant.now(); Map<String,Object> trace = new LinkedHashMap<>(body);
        trace.putAll(Map.of("id",traceId,"tenantId",tenant,"sessionId",sessionId,"agentId",session.get("agentId"),"createdAt",now,"updatedAt",now));
        records.save(new StoredRecord(tenant,"TRACE",traceId.toString(),traceId.toString(),json(trace),now));
        appendLocks.saveAndFlush(new EvidenceAppendLock(tenant,traceId.toString()));
        for (Map<String,Object> span : spans) {
            UUID spanId = UUID.fromString(Objects.toString(span.get("spanId"),"")); Map<String,Object> data = new LinkedHashMap<>(span);
            data.putAll(Map.of("id",spanId,"tenantId",tenant,"traceId",traceId,"createdAt",now,"updatedAt",now));
            records.save(new StoredRecord(tenant,"SPAN",spanId.toString(),traceId+":"+String.format(Locale.ROOT,"%010d",((Number)span.get("sequenceNo")).intValue()),json(data),now));
            appendEvidence(tenant,traceId,"SPAN_RECORDED",redact(data));
        }
        saveIdempotency(tenant,"POST:/api/v1/sessions/"+sessionId+"/traces",idemKey,body,traceId);
        return Map.of("traceId",traceId,"acceptedSpanCount",spans.size(),"status","ACCEPTED");
    }

    @Transactional(readOnly = true)
    public Map<String,Object> timeline(UUID tenant, UUID traceId, int page, int size, String eventType) {
        findKind(tenant,traceId,"TRACE");
        List<Map<String,Object>> events = evidenceRows(tenant,traceId).stream()
                .map(r -> parse(r.payload)).filter(e -> eventType == null || eventType.equals(e.get("eventType"))).toList();
        int from=Math.min(page*size,events.size()),to=Math.min(from+size,events.size()); return page(events.subList(from,to),page,size,events.size());
    }

    @Transactional
    public Map<String,Object> decide(UUID tenant, String idemKey, Map<String,Object> body) {
        UUID prior=idempotentResource(tenant,"POST:/api/v1/governance/decisions",idemKey,body);
        if (prior != null) return get(tenant,prior,"DECISION");
        UUID agentId=uuid(body,"agentId"),toolId=uuid(body,"toolId"),traceId=uuid(body,"traceId"),spanId=uuid(body,"spanId");
        StoredRecord agentRow=findKind(tenant,agentId,"AGENT"),toolRow=findKind(tenant,toolId,"TOOL"); findKind(tenant,traceId,"TRACE");
        Map<String,Object> agent=parse(agentRow.payload),tool=parse(toolRow.payload);
        String toolKey=Objects.toString(tool.get("toolKey"),""); Map<String,Object> input=body.get("input") instanceof Map<?,?> m ? (Map<String,Object>)m : Map.of();
        Map<String,Object> context=body.get("context") instanceof Map<?,?> m ? (Map<String,Object>)m : Map.of();
        String subject=Objects.toString(body.get("requestedBy"),"demo-operator");
        PolicyResult result;
        try{result=policyEngine.evaluate(toolKey,Objects.toString(tool.get("riskLevel"),"LOW"),subject,input,context);}
        catch(RuntimeException unavailable){result=new PolicyResult("DENY",1,"Policy engine unavailable; fail-closed decision.");}
        String action=result.action(),reason=result.reason(); double risk=result.riskScore();
        UUID decisionId=UUID.randomUUID(); Instant now=Instant.now(); UUID approvalId=null;
        Map<String,Object> d=new LinkedHashMap<>(); d.put("decisionId",decisionId);d.put("id",decisionId);d.put("tenantId",tenant);d.put("traceId",traceId);d.put("spanId",spanId);d.put("agentId",agentId);d.put("agentVersion",agent.get("version"));d.put("toolId",toolId);d.put("toolKey",toolKey);d.put("toolVersion",tool.get("version"));d.put("action",action);d.put("riskScore",risk);d.put("policyVersion","demo-policy-v1");d.put("reasons",List.of(reason));d.put("decidedAt",now);d.put("createdAt",now);d.put("updatedAt",now);
        if(action.equals("REQUIRE_APPROVAL")) { approvalId=UUID.randomUUID(); d.put("approvalId",approvalId);
            Instant expiresAt=now.plus(APPROVAL_TTL);int requiredApprovals=isProductionRestart(toolKey,input,context)?productionApprovalCount:1;
            Map<String,Object> binding=map("agentId",agentId,"agentVersion",agent.get("version"),"toolId",toolId,"toolVersion",tool.get("version"),"target",input.getOrDefault("target",input.getOrDefault("resource",input)),"input",input,"requestedBy",subject,"policyVersion","demo-policy-v1","expiresAt",expiresAt);
            String requestBinding=hash(json(binding));d.put("requestBinding",requestBinding);d.put("bindingSnapshot",binding);
            Map<String,Object> a=new LinkedHashMap<>(); a.put("id",approvalId);a.put("tenantId",tenant);a.put("status","PENDING");a.put("toolCallId",spanId);a.put("requestedBy",subject);a.put("requestedAt",now);a.put("expiresAt",expiresAt);a.put("decisionId",decisionId);a.put("requestBinding",requestBinding);a.put("bindingSnapshot",binding);a.put("target",binding.get("target"));a.put("input",input);a.put("toolId",toolId);a.put("toolVersion",tool.get("version"));a.put("agentId",agentId);a.put("agentVersion",agent.get("version"));a.put("riskReason",reason);a.put("policyVersion","demo-policy-v1");a.put("requiredApprovals",requiredApprovals);a.put("approvedBy",new ArrayList<String>());a.put("createdAt",now);a.put("updatedAt",now);
            records.save(new StoredRecord(tenant,"APPROVAL",approvalId.toString(),approvalId.toString(),json(a),now)); appendEvidence(tenant,traceId,"APPROVAL_REQUESTED",Map.of("approvalId",approvalId,"reason",reason,"requestedBy",subject));
        }
        records.save(new StoredRecord(tenant,"DECISION",decisionId.toString(),decisionId.toString(),json(d),now)); appendEvidence(tenant,traceId,"POLICY_DECISION",Map.of("decisionId",decisionId,"action",action,"riskScore",risk,"reason",reason,"policyVersion","demo-policy-v1"));
        saveIdempotency(tenant,"POST:/api/v1/governance/decisions",idemKey,body,decisionId); return d;
    }

    @Transactional
    public Map<String,Object> approve(UUID tenant, UUID id, String identity, String idemKey, Map<String,Object> body) {
        String route="POST:/api/v1/approvals/"+id+"/decision";
        UUID prior=idempotentResource(tenant,route,idemKey,body);
        if(prior!=null)return get(tenant,id,"APPROVAL");
        StoredRecord row=records.lockRecord(tenant,"APPROVAL",id.toString()).orElseThrow(ApiException::notFound);Map<String,Object> a=parse(row.payload);Instant now=Instant.now();
        if(!"PENDING".equals(a.get("status")))throw ApiException.conflict("Approval is no longer pending");
        UUID decisionId=UUID.fromString(Objects.toString(a.get("decisionId")));Map<String,Object>d=get(tenant,decisionId,"DECISION");
        UUID traceId=UUID.fromString(Objects.toString(d.get("traceId")));
        if(Instant.parse(Objects.toString(a.get("expiresAt"))).isBefore(now)){
            a.put("status","EXPIRED");a.put("updatedAt",now);row.payload=json(a);records.save(row);
            appendEvidence(tenant,traceId,"APPROVAL_EXPIRED",Map.of("approvalId",id));saveIdempotency(tenant,route,idemKey,body,id);return a;
        }
        validateApprovalBinding(tenant,a,d,body);
        if(Objects.toString(a.get("requestedBy")).equals(identity))throw new ApiException(HttpStatus.FORBIDDEN,"SEPARATION_OF_DUTIES","Requester cannot decide their own approval");
        String requested=Objects.toString(body.get("decision"),"");String reason=Objects.toString(body.get("reason"),"").trim();
        if(!Set.of("APPROVED","REJECTED").contains(requested))throw new IllegalArgumentException("decision must be APPROVED or REJECTED");
        if(reason.isEmpty()||reason.length()>2000)throw new IllegalArgumentException("reason must contain 1 to 2000 characters");
        List<String> approvedBy=(List<String>)a.getOrDefault("approvedBy",new ArrayList<String>());
        if(approvedBy.contains(identity))throw ApiException.conflict("Reviewer has already voted on this approval");
        if(requested.equals("REJECTED")){
            a.put("status","REJECTED");a.put("decidedBy",identity);a.put("decisionReason",reason);a.put("decidedAt",now);
            appendEvidence(tenant,traceId,"APPROVAL_REJECTED",Map.of("approvalId",id,"decidedBy",identity,"reason",reason));
        }else{
            approvedBy=new ArrayList<>(approvedBy);approvedBy.add(identity);a.put("approvedBy",approvedBy);
            int required=((Number)a.getOrDefault("requiredApprovals",1)).intValue();
            if(approvedBy.size()>=required){
                a.put("status","APPROVED");a.put("decidedBy",identity);a.put("decisionReason",reason);a.put("decidedAt",now);
                ExecutionResult execution;
                try{execution=executionAdapter.execute((Map<String,Object>)a.get("bindingSnapshot"));}
                catch(RuntimeException failure){execution=new ExecutionResult("FAILED",Map.of("message","Execution adapter failed; no execution is confirmed."),Instant.now());}
                a.put("executionStatus",execution.status());a.put("executionResult",execution.result());a.put("executionCompletedAt",execution.completedAt());
                appendEvidence(tenant,traceId,"APPROVAL_APPROVED",Map.of("approvalId",id,"decidedBy",identity,"approvedBy",approvedBy,"executionStatus",execution.status()));
                appendEvidence(tenant,traceId,"TOOL_EXECUTION_"+execution.status(),Map.of("approvalId",id,"decisionId",decisionId,"status",execution.status(),"result",execution.result()));
            }else{
                a.put("status","PENDING");appendEvidence(tenant,traceId,"APPROVAL_VOTE_RECORDED",Map.of("approvalId",id,"decidedBy",identity,"approvalCount",approvedBy.size(),"requiredApprovals",required));
            }
        }
        a.put("updatedAt",now);row.payload=json(a);records.save(row);saveIdempotency(tenant,route,idemKey,body,id);return a;
    }

    private void validateApprovalBinding(UUID tenant,Map<String,Object> approval,Map<String,Object> decision,Map<String,Object> body){
        Object snapshot=approval.get("bindingSnapshot");
        if(!(snapshot instanceof Map<?,?> binding)||!Objects.equals(snapshot,decision.get("bindingSnapshot"))||!Objects.equals(approval.get("requestBinding"),decision.get("requestBinding"))||!Objects.equals(approval.get("requestBinding"),hash(json(snapshot))))throw ApiException.conflict("Approval request binding changed");
        if(!Objects.equals(approval.get("expiresAt"),binding.get("expiresAt"))||!Objects.equals(approval.get("requestedBy"),binding.get("requestedBy"))||!Objects.equals(approval.get("toolId"),binding.get("toolId"))||!Objects.equals(approval.get("toolVersion"),binding.get("toolVersion"))||!Objects.equals(approval.get("agentId"),binding.get("agentId"))||!Objects.equals(approval.get("agentVersion"),binding.get("agentVersion"))||!Objects.equals(approval.get("policyVersion"),binding.get("policyVersion")))throw ApiException.conflict("Approval snapshot fields do not match their binding");
        if(body.containsKey("requestBinding")&&!Objects.equals(approval.get("requestBinding"),body.get("requestBinding")))throw ApiException.conflict("Approval parameters changed");
        if(body.containsKey("input")&&!Objects.equals(approval.get("input"),body.get("input")))throw ApiException.conflict("Approval input changed");
        if(body.containsKey("target")&&!Objects.equals(approval.get("target"),body.get("target")))throw ApiException.conflict("Approval target changed");
        UUID toolId=UUID.fromString(Objects.toString(approval.get("toolId")));Map<String,Object> tool=get(tenant,toolId,"TOOL");
        UUID agentId=UUID.fromString(Objects.toString(approval.get("agentId")));Map<String,Object> agent=get(tenant,agentId,"AGENT");
        if(!Objects.equals(tool.get("version"),approval.get("toolVersion"))||!Objects.equals(agent.get("version"),approval.get("agentVersion")))throw ApiException.conflict("Tool or agent version changed since approval");
    }

    private boolean isProductionRestart(String toolKey,Map<String,Object> input,Map<String,Object> context){return toolKey.contains("restart")&&("PRODUCTION".equalsIgnoreCase(Objects.toString(context.get("environment"),""))||"prod".equalsIgnoreCase(Objects.toString(input.get("environment"),"")));}

    @Transactional
    public Map<String,Object> verify(UUID tenant, UUID traceId, Integer from, Integer to) {
        findKind(tenant,traceId,"TRACE");List<StoredRecord> rows=evidenceRows(tenant,traceId);int total=rows.size();
        int start=from==null?1:from,end=to==null?total:to;boolean validRange=start>=1&&end>=start&&end<=total&&total>0;
        String previous="";Integer broken=null;List<Map<String,Object>> validEvents=new ArrayList<>();
        for(int index=0;index<rows.size();index++){
            Map<String,Object> event=parse(rows.get(index).payload);int sequence=((Number)event.get("sequenceNo")).intValue();
            if(sequence!=index+1){broken=index+1;break;}
            if(!Objects.equals(event.get("previousHash"),previous)){broken=sequence;break;}
            String computedPayload="sha256:"+hash(json(event.get("summary")));
            if(!Objects.equals(event.get("payloadHash"),computedPayload)){broken=sequence;break;}
            String computedEvent=eventHash(tenant,traceId,sequence,Objects.toString(event.get("eventType")),computedPayload,previous);
            if(!Objects.equals(event.get("eventHash"),computedEvent)){broken=sequence;break;}
            previous=computedEvent;if(sequence>=start&&sequence<=end)validEvents.add(event);
        }
        EvidenceAppendLock manifest=appendLocks.findByTenantIdAndTraceExternalId(tenant,traceId.toString()).orElse(null);
        int manifestCount=manifest==null?-1:manifest.eventCount;String manifestTail=manifest==null?"":manifest.lastHash;
        if(broken==null&&(manifestCount!=total||!Objects.equals(manifestTail,previous)))broken=total==0?1:total;
        if(!validRange&&broken==null)broken=start;
        if(broken==null&&validEvents.isEmpty())broken=start;
        boolean valid=broken==null&&validRange;
        return map("traceId",traceId,"valid",valid,"checkedEvents",valid?validEvents.size():Math.max(0,validEvents.size()),"firstHash",validEvents.isEmpty()?null:validEvents.get(0).get("eventHash"),"lastHash",validEvents.isEmpty()?null:validEvents.get(validEvents.size()-1).get("eventHash"),"brokenAtSequence",broken,"verifiedAt",Instant.now());
    }

    private void appendEvidence(UUID tenant,UUID traceId,String type,Map<String,Object> summary){
        EvidenceAppendLock manifest=appendLocks.lock(tenant,traceId.toString()).orElseThrow(()->ApiException.conflict("Evidence chain manifest is missing"));
        List<StoredRecord> prior=evidenceRows(tenant,traceId);int seq=prior.size()+1;String prev=prior.isEmpty()?"":Objects.toString(parse(prior.get(prior.size()-1).payload).get("eventHash"));String payloadHash="sha256:"+hash(json(summary));String eventHash=eventHash(tenant,traceId,seq,type,payloadHash,prev);Instant now=Instant.now();UUID eventId=UUID.randomUUID();
        if(manifest.eventCount!=prior.size()||!Objects.equals(manifest.lastHash,prev))throw ApiException.conflict("Evidence chain manifest is inconsistent");
        Map<String,Object> event=map("id",eventId,"tenantId",tenant,"traceId",traceId,"sequenceNo",seq,"eventType",type,"occurredAt",now,"previousHash",prev,"payloadHash",payloadHash,"eventHash",eventHash,"summary",summary,"createdAt",now);
        records.save(new StoredRecord(tenant,"EVIDENCE",eventId.toString(),traceId+":"+String.format(Locale.ROOT,"%010d",seq),json(event),now));
        manifest.eventCount=seq;manifest.lastHash=eventHash;appendLocks.save(manifest);
    }
    private List<StoredRecord> evidenceRows(UUID tenant,UUID traceId){return records.findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(tenant,"EVIDENCE",traceId+":");}
    private String eventHash(UUID tenant,UUID trace,int seq,String type,String payloadHash,String previous){return "sha256:"+hash(lengthPrefixed(List.of(tenant.toString(),trace.toString(),Integer.toString(seq),type,payloadHash,previous)));}
    private byte[] lengthPrefixed(List<String> fields){java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();for(String field:fields){byte[] bytes=field.getBytes(StandardCharsets.UTF_8);output.write((bytes.length>>>24)&255);output.write((bytes.length>>>16)&255);output.write((bytes.length>>>8)&255);output.write(bytes.length&255);output.writeBytes(bytes);}return output.toByteArray();}
    private UUID idempotentResource(UUID tenant,String route,String key,Object body){if(key==null||key.length()<8||key.length()>200)throw new IllegalArgumentException("Idempotency-Key must contain 8 to 200 characters");return idempotency.findByTenantIdAndRouteAndKey(tenant,route,key).map(i->{if(i.expiresAt.isBefore(Instant.now())){ idempotency.delete(i);return null;}if(!i.requestHash.equals(hash(json(body))))throw ApiException.conflict("Idempotency key reused with a different request");return i.resourceId;}).orElse(null);}
    private void saveIdempotency(UUID tenant,String route,String key,Object body,UUID resource){idempotency.save(new IdempotencyRecord(tenant,route,key,hash(json(body)),resource,Instant.now().plus(Duration.ofHours(24))));}
    private StoredRecord findKind(UUID tenant,UUID id,String kind){return records.findByTenantIdAndKindAndExternalId(tenant,kind,id.toString()).orElseThrow(ApiException::notFound);}
    private void requireKind(UUID tenant,UUID id,String kind){findKind(tenant,id,kind);}
    private UUID uuid(Map<String,Object> m,String key){try{return UUID.fromString(Objects.toString(m.get(key),""));}catch(Exception e){throw new IllegalArgumentException(key+" must be a UUID");}}
    private List<Map<String,Object>> castList(Object value){if(!(value instanceof List<?> list))throw new IllegalArgumentException("spans is required");return list.stream().map(v->{if(!(v instanceof Map<?,?>))throw new IllegalArgumentException("span must be an object");return (Map<String,Object>)v;}).toList();}
    private Map<String,Object> redact(Map<String,Object> input){Map<String,Object> out=new TreeMap<>();input.forEach((k,v)->out.put(k,k.toLowerCase(Locale.ROOT).matches(".*(token|secret|password|email|prompt|content).*")?"[REDACTED]":redactValue(v)));return out;}
    private Object redactValue(Object value){
        if(value instanceof Map<?,?> source){Map<String,Object> clean=new TreeMap<>();source.forEach((key,item)->{String name=Objects.toString(key);clean.put(name,name.toLowerCase(Locale.ROOT).matches(".*(token|secret|password|email|prompt|content).*")?"[REDACTED]":redactValue(item));});return clean;}
        if(value instanceof List<?> list)return list.stream().map(this::redactValue).toList();
        return value;
    }
    private Map<String,Object> page(List<?> items,int page,int size,int total){return map("items",items,"page",page,"size",size,"totalElements",total,"totalPages",(int)Math.ceil((double)total/size));}
    private Map<String,Object> map(Object... pairs){Map<String,Object> result=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);return result;}
    private String json(Object o){try{return mapper.writeValueAsString(o);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private Map<String,Object> parse(String text){try{return mapper.readValue(text,new com.fasterxml.jackson.core.type.TypeReference<>(){});}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private String hash(String input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private String hash(byte[] input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));}catch(Exception e){throw new IllegalStateException(e);}}
}

