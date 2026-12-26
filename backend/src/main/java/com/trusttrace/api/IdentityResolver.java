package com.trusttrace.api;

public interface IdentityResolver {
    PrincipalIdentity resolve(String demoIdentityHeader);
}
