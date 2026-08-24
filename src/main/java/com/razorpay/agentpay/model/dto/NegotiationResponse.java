package com.razorpay.agentpay.model.dto;

import com.razorpay.agentpay.model.enums.TransactionState;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NegotiationResponse {

    private String resourceId;
    private String agentId;
    private String negotiationId;

    /** The original asking price in paise. */
    private Long basePricePaise;

    /** The buyer agent's counter-bid in paise. */
    private Long offeredPricePaise;

    /** The merchant's absolute floor price in paise. */
    private Long floorPricePaise;

    /** Whether the negotiation was accepted or rejected. */
    private TransactionState outcome;

    /** If accepted: Razorpay order ID for the discounted transaction. */
    private String razorpayOrderId;

    /** Human-readable explanation of the negotiation result. */
    private String message;

    /** SHA-256 hash of the ledger entry recording this negotiation outcome. */
    private String ledgerHash;

    /** ISO-8601 timestamp. */
    private String timestamp;
}
