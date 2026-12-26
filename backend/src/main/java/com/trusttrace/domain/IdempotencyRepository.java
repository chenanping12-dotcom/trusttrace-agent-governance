package com.trusttrace.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, UUID> {
    Optional<IdempotencyRecord> findByTenantIdAndRouteAndKey(UUID tenantId, String route, String key);
}
