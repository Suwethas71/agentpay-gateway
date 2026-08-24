package com.razorpay.agentpay.model.enums;

/**
 * Deterministic state machine for agentic transaction lifecycle.
 * 
 * Valid transitions:
 *   INITIATED -> GATED -> ORDER_CREATED -> PAYMENT_CAPTURED
 *   INITIATED -> FAILED_POLICY_VIOLATION
 *   GATED -> GATEWAY_ERROR
 *   NEGOTIATION_INITIATED -> NEGOTIATION_ACCEPTED -> ORDER_CREATED
 *   NEGOTIATION_INITIATED -> NEGOTIATION_REJECTED
 */
public enum TransactionState {

    /** Transaction has been received and is being validated. */
    INITIATED,

    /** Price attestation and spend policy checks have passed. */
    GATED,

    /** Razorpay order has been created successfully. */
    ORDER_CREATED,

    /** Payment has been captured by Razorpay webhook. */
    PAYMENT_CAPTURED,

    /** Transaction was rejected due to spend policy violation. */
    FAILED_POLICY_VIOLATION,

    /** Transaction failed due to upstream Razorpay error. */
    GATEWAY_ERROR,

    /** Price conflict detected: LLM-supplied price does not match DB truth. */
    FAILED_PRICE_CONFLICT,

    /** Negotiation round has been initiated by buyer agent. */
    NEGOTIATION_INITIATED,

    /** Counter-bid accepted; order will be created at negotiated price. */
    NEGOTIATION_ACCEPTED,

    /** Counter-bid rejected; below merchant margin floor. */
    NEGOTIATION_REJECTED
}
