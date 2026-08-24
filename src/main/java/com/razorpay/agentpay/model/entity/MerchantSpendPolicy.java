package com.razorpay.agentpay.model.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "merchant_spend_policies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchantSpendPolicy {

    @Id
    @Column(name = "id", length = 64)
    private String id;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    /**
     * Maximum amount (in paise) allowed for a single transaction.
     * Any order exceeding this is rejected before hitting Razorpay.
     */
    @Column(name = "max_single_tx_limit_paise", nullable = false)
    private Long maxSingleTxLimitPaise;

    /**
     * Maximum cumulative daily spend (in paise) across all agents.
     * Enforced by summing today's ORDER_CREATED ledger entries.
     */
    @Column(name = "daily_spend_cap_paise", nullable = false)
    private Long dailySpendCapPaise;

    @Column(name = "is_active")
    @Builder.Default
    private Boolean isActive = true;
}
