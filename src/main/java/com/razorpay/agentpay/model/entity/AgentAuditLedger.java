package com.razorpay.agentpay.model.entity;

import com.razorpay.agentpay.model.enums.TransactionState;
import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "agent_audit_ledger")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentAuditLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "agent_id", nullable = false, length = 64)
    private String agentId;

    @Column(name = "client_order_id", nullable = false, length = 128)
    private String clientOrderId;

    @Column(name = "amount_paise", nullable = false)
    private Long amountPaise;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 64)
    private TransactionState state;

    /**
     * SHA-256 hash of the previous ledger entry for this agent.
     * Genesis block uses "0000000000000000000000000000000000000000000000000000000000000000".
     */
    @Column(name = "previous_hash", nullable = false, length = 64)
    private String previousHash;

    /**
     * SHA-256(previousHash + ":" + agentId + ":" + clientOrderId + ":" + amountPaise + ":" + state + ":" + createdAt)
     */
    @Column(name = "current_hash", nullable = false, length = 64)
    private String currentHash;

    @Column(name = "razorpay_order_id", length = 128)
    private String razorpayOrderId;

    @Column(name = "log_detail", columnDefinition = "TEXT")
    private String logDetail;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }
}
