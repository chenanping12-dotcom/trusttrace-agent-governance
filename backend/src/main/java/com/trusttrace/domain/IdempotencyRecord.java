package com.trusttrace.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "idempotency_records_v2", uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "route", "idem_key"}))
public class IdempotencyRecord {
    @Id public UUID id;
    @Column(name = "tenant_id", nullable = false) public UUID tenantId;
    @Column(nullable = false, length = 200) public String route;
    @Column(name = "idem_key", nullable = false, length = 200) public String key;
    @Column(name = "request_hash", nullable = false, length = 64) public String requestHash;
    @Column(name = "resource_id", nullable = false) public UUID resourceId;
    @Column(name = "expires_at", nullable = false) public Instant expiresAt;
    protected IdempotencyRecord() {}
    public IdempotencyRecord(UUID tenantId, String route, String key, String requestHash, UUID resourceId, Instant expiresAt) {
        this.id = UUID.randomUUID(); this.tenantId = tenantId; this.route = route; this.key = key;
        this.requestHash = requestHash; this.resourceId = resourceId; this.expiresAt = expiresAt;
    }
}
