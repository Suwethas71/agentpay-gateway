package com.razorpay.agentpay.exception;

/**
 * Thrown when the LLM-supplied price does not match the database source of truth.
 * This is a critical zero-trust guardrail: AI agents can hallucinate prices,
 * and this exception ensures no financial transaction proceeds on false data.
 */
public class PriceConflictException extends RuntimeException {

    private final long claimedAmountPaise;
    private final long actualAmountPaise;

    public PriceConflictException(long claimedAmountPaise, long actualAmountPaise) {
        super(String.format(
                "PRICE_CONFLICT: Agent claimed %d paise but DB truth is %d paise. " +
                "Possible LLM context drift or hallucination detected.",
                claimedAmountPaise, actualAmountPaise));
        this.claimedAmountPaise = claimedAmountPaise;
        this.actualAmountPaise = actualAmountPaise;
    }

    public long getClaimedAmountPaise() {
        return claimedAmountPaise;
    }

    public long getActualAmountPaise() {
        return actualAmountPaise;
    }
}
