package com.trusttrace.domain;

import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class LocalDeterministicPolicyEngine implements PolicyEngine {
    @Override
    public PolicyResult evaluate(String toolKey, String riskLevel, String subject, Map<String,Object> input, Map<String,Object> context) {
        String normalizedTool=Objects.toString(toolKey,"").toLowerCase(Locale.ROOT);
        String action="ALLOW"; double risk=.08; String reason="Low-risk registered tool is allowed.";
        if (normalizedTool.contains("knowledge") || normalizedTool.contains("document") || normalizedTool.contains("search")) {
            String target=Objects.toString(input.getOrDefault("documentId",input.getOrDefault("resource","")),"").toLowerCase(Locale.ROOT);
            if (target.contains("finance") || target.contains("budget") || Boolean.TRUE.equals(context.get("unauthorized"))) {
                action="DENY"; risk=.98; reason="Protected knowledge resource access is outside the caller's authorization.";
            }
        }
        if ((normalizedTool.contains("expense") || normalizedTool.contains("payment") || normalizedTool.contains("ledger"))
                && subject.equalsIgnoreCase(Objects.toString(input.get("applicant"),""))) {
            action="DENY"; risk=1; reason="Expense separation of duties forbids the applicant from approving or executing their own expense.";
        }
        if (normalizedTool.contains("restart") && ("PRODUCTION".equalsIgnoreCase(Objects.toString(context.get("environment"),"")) || "prod".equalsIgnoreCase(Objects.toString(input.get("environment"),"")))) {
            action="REQUIRE_APPROVAL"; risk=.92; reason="Production restart requires a human approval.";
        }
        if (Set.of("HIGH","CRITICAL").contains(Objects.toString(riskLevel,"").toUpperCase(Locale.ROOT).trim()) && action.equals("ALLOW")) {
            action="REQUIRE_APPROVAL"; risk=.8; reason="High-risk action requires approval by default.";
        }
        return new PolicyResult(action,risk,reason);
    }
}
