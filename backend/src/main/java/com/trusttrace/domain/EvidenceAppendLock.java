package com.trusttrace.domain;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name="evidence_append_locks",uniqueConstraints=@UniqueConstraint(columnNames={"tenant_id","trace_external_id"}))
public class EvidenceAppendLock {
    @Id @GeneratedValue(strategy=GenerationType.UUID) public UUID id;
    @Column(name="tenant_id",nullable=false) public UUID tenantId;
    @Column(name="trace_external_id",nullable=false,length=240) public String traceExternalId;
    @Column(name="event_count",nullable=false) public int eventCount;
    @Column(name="last_hash",nullable=false,length=72) public String lastHash="";
    @Version public Long version;
    protected EvidenceAppendLock(){}
    public EvidenceAppendLock(UUID tenant,String trace){this.tenantId=tenant;this.traceExternalId=trace;}
}
