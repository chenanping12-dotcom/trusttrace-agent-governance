package com.trusttrace.domain;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.Map;

@Component
@ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="true")
public class LocalDemoToolExecutionAdapter implements ToolExecutionAdapter {
    @Override public ExecutionResult execute(Map<String,Object> approvedSnapshot) {
        return new ExecutionResult("SIMULATED",Map.of("message","Demo adapter recorded authorization; no downstream system was called."),Instant.now());
    }
}
