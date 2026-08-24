package com.razorpay.agentpay.exception;

/**
 * Thrown when a transaction would violate merchant spending policies.
 * Hard-coded limits cannot be overridden by any agent or LLM.
 */
public class PolicyViolationException extends RuntimeException {

    private final String policyId;
    private final String violationType;

    public PolicyViolationException(String policyId, String violationType, String message) {
        super(message);
        this.policyId = policyId;
        this.violationType = violationType;
    }

    public String getPolicyId() {
        return policyId;
    }

    public String getViolationType() {
        return violationType;
    }
}
