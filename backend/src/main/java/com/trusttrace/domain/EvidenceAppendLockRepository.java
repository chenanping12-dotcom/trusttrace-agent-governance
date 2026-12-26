package com.trusttrace.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface EvidenceAppendLockRepository extends JpaRepository<EvidenceAppendLock,UUID> {
    Optional<EvidenceAppendLock> findByTenantIdAndTraceExternalId(UUID tenant,String trace);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from EvidenceAppendLock l where l.tenantId=:tenant and l.traceExternalId=:trace")
    Optional<EvidenceAppendLock> lock(@Param("tenant")UUID tenant,@Param("trace")String trace);
}
