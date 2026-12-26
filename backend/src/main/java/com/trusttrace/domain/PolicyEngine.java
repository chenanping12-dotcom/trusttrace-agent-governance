package com.trusttrace.domain;

import java.util.Map;

public interface PolicyEngine {
    PolicyResult evaluate(String toolKey, String riskLevel, String subject, Map<String,Object> input, Map<String,Object> context);
}
