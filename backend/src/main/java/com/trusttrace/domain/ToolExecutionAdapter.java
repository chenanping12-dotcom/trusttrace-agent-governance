package com.trusttrace.domain;

import java.util.Map;

public interface ToolExecutionAdapter {
    ExecutionResult execute(Map<String,Object> approvedSnapshot);
}
