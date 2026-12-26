package com.trusttrace.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
@ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="false",matchIfMissing=true)
public class JwtIdentityResolver implements IdentityResolver {
    @Override public PrincipalIdentity resolve(String ignoredHeader) {
        Authentication authentication=SecurityContextHolder.getContext().getAuthentication();
        if(!(authentication instanceof JwtAuthenticationToken jwt) || !authentication.isAuthenticated()) throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,"AUTHENTICATION_REQUIRED","Bearer authentication is required");
        String tenant=jwt.getToken().getClaimAsString("tenant_id");
        if(tenant==null)throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN,"TENANT_CLAIM_REQUIRED","Bearer token has no tenant_id claim");
        Set<String> roles=new HashSet<>();Object claims=jwt.getToken().getClaims().get("roles");
        if(claims instanceof Collection<?> values) values.forEach(value->roles.add(Objects.toString(value)));
        jwt.getAuthorities().forEach(a->{String authority=a.getAuthority();if(authority.startsWith("SCOPE_"))roles.add(authority.substring(6));if(authority.startsWith("ROLE_"))roles.add(authority.substring(5));});
        try{return new PrincipalIdentity(UUID.fromString(tenant),jwt.getToken().getSubject(),Set.copyOf(roles));}
        catch(IllegalArgumentException ex){throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN,"INVALID_TENANT_CLAIM","Bearer tenant_id claim must be a UUID");}
    }
}
