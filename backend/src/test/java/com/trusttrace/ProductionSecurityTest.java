package com.trusttrace;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:trusttrace-security;DB_CLOSE_DELAY=-1","trusttrace.demo.enabled=false","trusttrace.security.jwt-secret=review-test-secret-with-at-least-32-bytes-long","trusttrace.cors.allowed-origins=https://console.example.com"})
@AutoConfigureMockMvc
class ProductionSecurityTest {
    @Autowired MockMvc mvc;
    @Test void productionRequiresBearerAndIgnoresDemoIdentityHeader()throws Exception{
        mvc.perform(get("/api/v1/agents")).andExpect(status().isUnauthorized()).andExpect(content().contentTypeCompatibleWith("application/problem+json")).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(get("/api/v1/agents").header("X-Demo-Identity","demo-other-tenant")).andExpect(status().isUnauthorized());
    }
    @Test void validBearerTenantAndRoleClaimsAreUsed()throws Exception{
        byte[] secret="review-test-secret-with-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8);
        JwtEncoder encoder=new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(new SecretKeySpec(secret,"HmacSHA256")));
        Instant now=Instant.now();JwtClaimsSet claims=JwtClaimsSet.builder().subject("signed-operator").issuedAt(now).expiresAt(now.plusSeconds(120)).claim("tenant_id","7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01").claim("roles",List.of("operator")).build();
        String token=encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
        mvc.perform(get("/api/v1/agents").header("Authorization","Bearer "+token).header("X-Demo-Identity","demo-other-tenant"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
    }
    @Test void productionCorsIsExactHttpsAllowlistAndKeepsProblemResponseHeaders()throws Exception{
        mvc.perform(options("/api/v1/agents").header("Origin","https://console.example.com").header("Access-Control-Request-Method","GET")
                .header("Access-Control-Request-Headers","authorization,idempotency-key,x-tenant-id"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","https://console.example.com"))
                .andExpect(header().string("Access-Control-Allow-Headers",org.hamcrest.Matchers.containsString("x-tenant-id")));
        mvc.perform(options("/api/v1/agents").header("Origin","http://localhost:5173").header("Access-Control-Request-Method","GET"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mvc.perform(get("/api/v1/agents").header("Origin","https://console.example.com"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("Access-Control-Allow-Origin","https://console.example.com"))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
}
