package com.trusttrace.domain;

import java.time.Instant;
import java.util.Map;

public record ExecutionResult(String status, Map<String,Object> result, Instant completedAt) {}
