package com.razorpay.agentpay.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {

    @Id
    @Column(name = "id", length = 64)
    private String id;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    /**
     * Source-of-truth price in paise (1 INR = 100 paise).
     * This is the ONLY trusted price — never trust LLM payloads.
     */
    @Column(name = "base_price_paise", nullable = false)
    private Long basePricePaise;

    /**
     * Minimum price the merchant will accept during x402 negotiation.
     * Bids below this floor are rejected outright.
     */
    @Column(name = "min_margin_floor_paise", nullable = false)
    private Long minMarginFloorPaise;

    @Column(name = "stock_quantity", nullable = false)
    private Integer stockQuantity;

    @Column(name = "created_at")
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }
}
