package com.razorpay.agentpay.model.dto;

import com.razorpay.agentpay.model.enums.TransactionState;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentCheckoutResponse {

    private String agentId;
    private String clientOrderId;
    private String productId;
    private Integer quantity;

    /** The verified amount that was actually charged (from DB, not from LLM). */
    private Long verifiedAmountPaise;

    /** Razorpay order ID (e.g., order_XXXXXXXXXXXXXX). */
    private String razorpayOrderId;

    /** Current state in the transaction lifecycle. */
    private TransactionState state;

    /** SHA-256 hash of the latest ledger entry for this transaction. */
    private String ledgerHash;

    /** Human-readable status message. */
    private String message;

    /** ISO-8601 timestamp of when the order was created. */
    private String timestamp;
}
