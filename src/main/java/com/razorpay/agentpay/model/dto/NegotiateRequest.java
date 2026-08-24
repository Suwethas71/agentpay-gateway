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
public class NegotiateRequest {

    /** Unique identifier for the autonomous buyer agent. */
    @NotBlank(message = "agent_id is required")
    private String agentId;

    /** Product / resource being negotiated. */
    @NotBlank(message = "resource_id is required")
    private String resourceId;

    /**
     * The buyer agent's counter-bid in paise.
     * Must be >= product.minMarginFloorPaise to be accepted.
     */
    @NotNull(message = "offer_amount_paise is required")
    @Min(value = 1, message = "offer_amount_paise must be positive")
    private Long offerAmountPaise;

    /** Client-generated idempotency key for the negotiation round. */
    @NotBlank(message = "negotiation_id is required")
    private String negotiationId;
}
