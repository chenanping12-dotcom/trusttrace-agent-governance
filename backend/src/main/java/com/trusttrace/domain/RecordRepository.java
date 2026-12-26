package com.trusttrace.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface RecordRepository extends JpaRepository<StoredRecord, UUID> {
    Optional<StoredRecord> findByTenantIdAndKindAndExternalId(UUID tenantId,String kind,String externalId);
    List<StoredRecord> findByTenantIdAndExternalId(UUID tenantId,String externalId);
    List<StoredRecord> findByTenantIdAndKindOrderByCreatedAtDesc(UUID tenantId, String kind);
    List<StoredRecord> findByTenantIdAndKindAndKey(UUID tenantId, String kind, String key);
    List<StoredRecord> findByTenantIdAndKindAndKeyOrderByCreatedAtAsc(UUID tenantId, String kind, String key);
    List<StoredRecord> findByTenantIdAndKindAndKeyStartingWithOrderByKeyAsc(UUID tenantId,String kind,String keyPrefix);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StoredRecord r where r.tenantId=:tenant and r.kind=:kind and r.externalId=:externalId")
    Optional<StoredRecord> lockRecord(@Param("tenant")UUID tenant,@Param("kind")String kind,@Param("externalId")String externalId);
}
