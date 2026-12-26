package com.trusttrace.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LegacyDataMigration implements ApplicationRunner {
    private final JdbcTemplate jdbc;private final RecordRepository records;private final IdempotencyRepository idempotency;private final EvidenceAppendLockRepository appendLocks;private final ObjectMapper mapper;
    private final Map<String,UUID> legacyIdMappings=new HashMap<>();
    public LegacyDataMigration(JdbcTemplate jdbc,RecordRepository records,IdempotencyRepository idempotency,EvidenceAppendLockRepository appendLocks,ObjectMapper mapper){this.jdbc=jdbc;this.records=records;this.idempotency=idempotency;this.appendLocks=appendLocks;this.mapper=mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true);}
    @Override @Transactional public void run(ApplicationArguments args){
        if(tableExists("domain_records"))migrateRecords();
        if(tableExists("idempotency_records"))migrateIdempotency();
    }
    private void migrateRecords(){
        List<Map<String,Object>> rows=jdbc.queryForList("select id, tenant_id, kind, record_key, payload, created_at from domain_records");
        Set<String> newTraces=new HashSet<>();
        Set<String> knownExternalKeys=new HashSet<>();Set<String> knownRecordKeys=new HashSet<>();
        for(StoredRecord existing:records.findAll()){
            knownExternalKeys.add(recordIdentity(existing.tenantId,existing.kind,existing.externalId));
            if(existing.key!=null)knownRecordKeys.add(recordIdentity(existing.tenantId,existing.kind,existing.key));
        }
        for(Map<String,Object> row:rows){
            UUID legacyId=uuid(row.get("id"));UUID tenant=uuid(row.get("tenant_id"));String kind=Objects.toString(row.get("kind"));Map<String,Object> payload=parse(text(row.get("payload")));String external=Objects.toString(payload.getOrDefault("id",row.get("id")));String oldKey=(String)row.get("record_key");
            String externalIdentity=recordIdentity(tenant,kind,external);
            if(knownExternalKeys.contains(externalIdentity)){
                records.findByTenantIdAndKindAndExternalId(tenant,kind,external).ifPresent(existing->legacyIdMappings.put(legacyId.toString(),existing.id));
                continue;
            }
            String key=kind.equals("EVIDENCE")?Objects.toString(payload.get("traceId"))+":"+String.format(Locale.ROOT,"%010d",((Number)payload.get("sequenceNo")).intValue()):oldKey;
            if(key!=null&&knownRecordKeys.contains(recordIdentity(tenant,kind,key))){
                records.findByTenantIdAndKindAndKey(tenant,kind,key).stream().findFirst().ifPresent(existing->legacyIdMappings.put(legacyId.toString(),existing.id));
                continue;
            }
            StoredRecord migrated=new StoredRecord(tenant,kind,external,key,json(payload),instant(row.get("created_at")));records.saveAndFlush(migrated);
            knownExternalKeys.add(externalIdentity);if(key!=null)knownRecordKeys.add(recordIdentity(tenant,kind,key));legacyIdMappings.put(legacyId.toString(),migrated.id);
            if(kind.equals("TRACE"))newTraces.add(tenant+":"+external);
        }
        for(Map<String,Object> row:rows){
            if(!"TRACE".equals(row.get("kind")))continue;UUID tenant=uuid(row.get("tenant_id"));String traceId=Objects.toString(parse(text(row.get("payload"))).getOrDefault("id",row.get("id")));
            if(!newTraces.contains(tenant+":"+traceId))continue;
            StoredRecord trace=records.findByTenantIdAndKindAndExternalId(tenant,"TRACE",traceId).orElseThrow();List<StoredRecord> events=records.findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(tenant,"EVIDENCE",traceId+":");String previous="";int sequence=0;
            for(StoredRecord eventRow:events){sequence++;Map<String,Object> event=parse(eventRow.payload);String payloadHash="sha256:"+hash(json(event.get("summary")));String type=Objects.toString(event.get("eventType"));String eventHash=eventHash(tenant,UUID.fromString(traceId),sequence,type,payloadHash,previous);event.put("sequenceNo",sequence);event.put("previousHash",previous);event.put("payloadHash",payloadHash);event.put("eventHash",eventHash);eventRow.payload=json(event);eventRow.key=traceId+":"+String.format(Locale.ROOT,"%010d",sequence);records.saveAndFlush(eventRow);previous=eventHash;}
            EvidenceAppendLock manifest=appendLocks.findByTenantIdAndTraceExternalId(tenant,traceId).orElseGet(()->new EvidenceAppendLock(tenant,traceId));manifest.eventCount=events.size();manifest.lastHash=events.isEmpty()?"":Objects.toString(parse(events.getLast().payload).get("eventHash"));appendLocks.saveAndFlush(manifest);
        }
    }
    private void migrateIdempotency(){
        List<Map<String,Object>> rows=jdbc.queryForList("select tenant_id, route, idem_key, request_hash, resource_id, expires_at from idempotency_records");
        Set<String> knownKeys=new HashSet<>();for(IdempotencyRecord existing:idempotency.findAll())knownKeys.add(idempotencyIdentity(existing.tenantId,existing.route,existing.key));
        for(Map<String,Object> row:rows){UUID tenant=uuid(row.get("tenant_id"));String route=Objects.toString(row.get("route")),key=Objects.toString(row.get("idem_key"));
            if(knownKeys.contains(idempotencyIdentity(tenant,route,key)))continue;
            UUID resource=legacyIdMappings.getOrDefault(Objects.toString(row.get("resource_id")),uuid(row.get("resource_id")));
            idempotency.saveAndFlush(new IdempotencyRecord(tenant,route,key,Objects.toString(row.get("request_hash")),resource,instant(row.get("expires_at"))));knownKeys.add(idempotencyIdentity(tenant,route,key));
        }
    }
    private String recordIdentity(UUID tenant,String kind,String value){return tenant+"|"+kind+"|"+value;}
    private String idempotencyIdentity(UUID tenant,String route,String key){return tenant+"|"+route+"|"+key;}
    private boolean tableExists(String table){try{return Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)connection->{for(String candidate:List.of(table,table.toUpperCase(Locale.ROOT))){try(var tables=connection.getMetaData().getTables(null,null,candidate,new String[]{"TABLE"})){if(tables.next())return true;}}return false;}));}catch(Exception ex){return false;}}
    private UUID uuid(Object value){return value instanceof UUID id?id:UUID.fromString(Objects.toString(value));}
    private String text(Object value){try{return value instanceof java.sql.Clob clob?clob.getSubString(1,(int)clob.length()):Objects.toString(value);}catch(java.sql.SQLException ex){throw new IllegalStateException("Cannot read legacy payload",ex);}}
    private Instant instant(Object value){if(value instanceof Instant instant)return instant;if(value instanceof java.sql.Timestamp timestamp)return timestamp.toInstant();if(value instanceof OffsetDateTime offset)return offset.toInstant();if(value instanceof java.util.Date date)return date.toInstant();return Instant.parse(Objects.toString(value));}
    private Map<String,Object> parse(String value){try{return mapper.readValue(value,new TypeReference<>(){});}catch(Exception ex){throw new IllegalStateException("Cannot migrate malformed legacy record",ex);}}
    private String json(Object value){try{return mapper.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private String eventHash(UUID tenant,UUID trace,int sequence,String type,String payloadHash,String previous){return "sha256:"+hash(lengthPrefixed(List.of(tenant.toString(),trace.toString(),Integer.toString(sequence),type,payloadHash,previous)));}
    private byte[] lengthPrefixed(List<String> fields){java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();for(String field:fields){byte[] bytes=field.getBytes(StandardCharsets.UTF_8);output.write((bytes.length>>>24)&255);output.write((bytes.length>>>16)&255);output.write((bytes.length>>>8)&255);output.write(bytes.length&255);output.writeBytes(bytes);}return output.toByteArray();}
    private String hash(String value){return hash(value.getBytes(StandardCharsets.UTF_8));}
    private String hash(byte[] value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));}catch(Exception ex){throw new IllegalStateException(ex);}}
}
