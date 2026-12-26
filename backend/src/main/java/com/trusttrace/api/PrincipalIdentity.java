package com.trusttrace.api;

import java.util.Set;
import java.util.UUID;

public record PrincipalIdentity(UUID tenantId, String subject, Set<String> roles) {}
