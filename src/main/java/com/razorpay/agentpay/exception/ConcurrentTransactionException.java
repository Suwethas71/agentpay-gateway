package com.razorpay.agentpay.exception;

/**
 * Thrown when a duplicate order is detected while a Redisson distributed
 * lock is already held for the same agent_id:client_order_id pair.
 * Prevents double-spending caused by parallel LLM tool execution.
 */
public class ConcurrentTransactionException extends RuntimeException {

    private final String agentId;
    private final String clientOrderId;

    public ConcurrentTransactionException(String agentId, String clientOrderId) {
        super(String.format(
                "CONCURRENT_ORDER_IN_FLIGHT: A transaction for agent '%s' with order '%s' " +
                "is already being processed. Duplicate rejected.",
                agentId, clientOrderId));
        this.agentId = agentId;
        this.clientOrderId = clientOrderId;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getClientOrderId() {
        return clientOrderId;
    }
}
