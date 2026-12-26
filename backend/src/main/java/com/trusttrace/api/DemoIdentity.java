package com.trusttrace.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="true")
public class DemoIdentity implements IdentityResolver {
    private final UUID primaryTenant;
    public DemoIdentity(@Value("${trusttrace.demo.tenant-id}") UUID primaryTenant) { this.primaryTenant = primaryTenant; }
    @Override public PrincipalIdentity resolve(String identity) {
        if(identity==null||identity.isBlank()||identity.equals("demo-operator"))return new PrincipalIdentity(primaryTenant,"demo-operator",Set.of("tenant_admin","operator","agent_runtime","auditor"));
        if(identity.equals("demo-reviewer"))return new PrincipalIdentity(primaryTenant,"demo-reviewer",Set.of("reviewer","operator","auditor"));
        if(identity.equals("demo-reviewer-2"))return new PrincipalIdentity(primaryTenant,"demo-reviewer-2",Set.of("reviewer","operator","auditor"));
        if(identity.equals("demo-other-tenant"))return new PrincipalIdentity(UUID.nameUUIDFromBytes("trusttrace-demo-other".getBytes(StandardCharsets.UTF_8)),"demo-other-tenant",Set.of("tenant_admin","operator","agent_runtime","auditor"));
        throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN,"DEMO_IDENTITY_NOT_ALLOWED","Demo identity is not on the server allowlist");
    }
}
