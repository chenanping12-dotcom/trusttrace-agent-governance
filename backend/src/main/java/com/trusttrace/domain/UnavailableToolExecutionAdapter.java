package com.trusttrace.domain;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.Map;

@Component
@ConditionalOnProperty(name="trusttrace.demo.enabled",havingValue="false",matchIfMissing=true)
public class UnavailableToolExecutionAdapter implements ToolExecutionAdapter {
    @Override public ExecutionResult execute(Map<String,Object> approvedSnapshot) {
        return new ExecutionResult("NOT_CONFIGURED",Map.of("message","No production tool execution adapter is configured."),Instant.now());
    }
}
