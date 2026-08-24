package com.razorpay.agentpay.model.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentCheckoutRequest {

    /** Unique identifier for the autonomous buyer agent. */
    @NotBlank(message = "agent_id is required")
    private String agentId;

    /** Client-generated idempotency key for this order. */
    @NotBlank(message = "client_order_id is required")
    private String clientOrderId;

    /** Product identifier to purchase. */
    @NotBlank(message = "product_id is required")
    private String productId;

    /** Quantity to purchase. */
    @NotNull(message = "quantity is required")
    @Min(value = 1, message = "quantity must be at least 1")
    private Integer quantity;

    /**
     * Agent-claimed total amount in paise.
     * This is the value the LLM believes is correct — it will be
     * verified against the database before any order is created.
     */
    @NotNull(message = "claimed_amount_paise is required")
    @Min(value = 1, message = "claimed_amount_paise must be positive")
    private Long claimedAmountPaise;

    /** Optional: merchant identifier (defaults to MERCHANT_RAZORPAY_TEST). */
    private String merchantId;
}
