package com.trusttrace.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "domain_records_v2", indexes = {@Index(name = "idx_record_tenant_kind_v2", columnList = "tenant_id,kind")},
        uniqueConstraints = {@UniqueConstraint(name="uq_record_tenant_kind_external",columnNames={"tenant_id","kind","external_id"}),@UniqueConstraint(name="uq_record_tenant_kind_key",columnNames={"tenant_id","kind","record_key"})})
public class StoredRecord {
    @Id @GeneratedValue(strategy=GenerationType.UUID) public UUID id;
    @Column(name = "tenant_id", nullable = false) public UUID tenantId;
    @Column(nullable = false, length = 40) public String kind;
    @Column(name="external_id",nullable=false,length=240) public String externalId;
    @Column(name = "record_key", length = 240) public String key;
    @Lob @Column(nullable = false) public String payload;
    @Column(name = "created_at", nullable = false) public Instant createdAt;
    @Version public Long version;

    protected StoredRecord() {}
    public StoredRecord(UUID tenantId, String kind, String externalId, String key, String payload, Instant createdAt) {
        this.tenantId = tenantId; this.kind = kind; this.externalId=externalId; this.key = key;
        this.payload = payload; this.createdAt = createdAt;
    }
}
