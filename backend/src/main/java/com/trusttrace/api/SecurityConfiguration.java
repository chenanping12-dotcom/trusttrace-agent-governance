package com.trusttrace.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.*;

@Configuration
public class SecurityConfiguration {
    @Bean SecurityFilterChain apiSecurity(HttpSecurity http,@Value("${trusttrace.demo.enabled:false}")boolean demoEnabled,
                                          CorsConfigurationSource corsConfigurationSource,
                                          ProblemAuthenticationEntryPoint authenticationEntryPoint,ProblemAccessDeniedHandler accessDeniedHandler)throws Exception{
        http.csrf(csrf->csrf.disable()).sessionManagement(session->session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.cors(cors->cors.configurationSource(corsConfigurationSource));
        if(demoEnabled)http.authorizeHttpRequests(auth->auth.anyRequest().permitAll());
        else http.authorizeHttpRequests(auth->auth.requestMatchers("/api/v1/health/**").permitAll().anyRequest().authenticated()).oauth2ResourceServer(oauth->oauth.jwt(Customizer.withDefaults()));
        http.exceptionHandling(errors->errors.authenticationEntryPoint(authenticationEntryPoint).accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }
    @Bean CorsConfigurationSource corsConfigurationSource(@Value("${trusttrace.demo.enabled:false}")boolean demoEnabled,
                                                          @Value("${trusttrace.cors.allowed-origins:}")String configuredOrigins){
        List<String> origins=Arrays.stream(configuredOrigins.split(",")).map(String::trim).filter(value->!value.isEmpty()).distinct().toList();
        for(String origin:origins)validateOrigin(origin,demoEnabled);
        CorsConfiguration cors=new CorsConfiguration();cors.setAllowedOrigins(origins);cors.setAllowedMethods(List.of("GET","POST","OPTIONS"));
        List<String> headers=new ArrayList<>(List.of("Authorization","Content-Type","Idempotency-Key","X-Request-Id","X-Tenant-Id"));
        if(demoEnabled)headers.add("X-Demo-Identity");
        cors.setAllowedHeaders(headers);cors.setExposedHeaders(List.of("X-Request-Id"));cors.setAllowCredentials(false);cors.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source=new UrlBasedCorsConfigurationSource();source.registerCorsConfiguration("/api/v1/**",cors);return source;
    }
    private void validateOrigin(String origin,boolean demoEnabled){
        if(origin.contains("*")||origin.equalsIgnoreCase("null"))throw new IllegalStateException("CORS origins must be exact origins, without wildcard or null");
        try{URI uri=URI.create(origin);String scheme=Objects.toString(uri.getScheme(),"");boolean validBase=(scheme.equals("https")||demoEnabled&&scheme.equals("http"))&&uri.getHost()!=null&&uri.getUserInfo()==null&&uri.getPath().isEmpty()&&uri.getQuery()==null&&uri.getFragment()==null;
            String host=Objects.toString(uri.getHost(),"").toLowerCase(Locale.ROOT).replace("[","").replace("]","");boolean local=Set.of("localhost","127.0.0.1","::1").contains(host);
            if(!validBase||demoEnabled&&!local)throw new IllegalStateException("CORS origin is not permitted by the active profile: "+origin);
        }catch(IllegalArgumentException ex){throw new IllegalStateException("Invalid CORS origin: "+origin,ex);}
    }
    @Bean @ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="false",matchIfMissing=true)
    JwtDecoder jwtDecoder(@Value("${trusttrace.security.jwt-secret}")String secret){
        byte[] bytes=secret.getBytes(StandardCharsets.UTF_8);if(bytes.length<32)throw new IllegalStateException("trusttrace.security.jwt-secret must contain at least 32 UTF-8 bytes");
        NimbusJwtDecoder decoder=NimbusJwtDecoder.withSecretKey(new SecretKeySpec(bytes,"HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator timestamps=new JwtTimestampValidator();
        decoder.setJwtValidator(jwt->{OAuth2TokenValidatorResult timestampResult=timestamps.validate(jwt);if(timestampResult.hasErrors())return timestampResult;
            if(jwt.getExpiresAt()==null||jwt.getSubject()==null||jwt.getClaimAsString("tenant_id")==null)return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token","JWT requires exp, sub and tenant_id claims",null));
            return OAuth2TokenValidatorResult.success();});
        return decoder;
    }
}
