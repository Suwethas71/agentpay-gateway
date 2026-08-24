package com.razorpay.agentpay.service;

import com.razorpay.agentpay.exception.PolicyViolationException;
import com.razorpay.agentpay.exception.PriceConflictException;
import com.razorpay.agentpay.model.entity.MerchantSpendPolicy;
import com.razorpay.agentpay.model.entity.Product;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.AgentAuditLedgerRepository;
import com.razorpay.agentpay.repository.MerchantSpendPolicyRepository;
import com.razorpay.agentpay.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Zero-Trust Price Attestation & Policy Gate (Pillar 2).
 *
 * Never trusts LLM-supplied prices. Re-queries PostgreSQL for actual unit prices
 * and enforces merchant spending policies before any payment is created.
 */
@Service
public class PriceVerificationService {

    private static final Logger log = LoggerFactory.getLogger(PriceVerificationService.class);

    private final ProductRepository productRepository;
    private final MerchantSpendPolicyRepository policyRepository;
    private final AgentAuditLedgerRepository ledgerRepository;

    @Value("${agentpay.merchant.default-id}")
    private String defaultMerchantId;

    public PriceVerificationService(ProductRepository productRepository,
                                     MerchantSpendPolicyRepository policyRepository,
                                     AgentAuditLedgerRepository ledgerRepository) {
        this.productRepository = productRepository;
        this.policyRepository = policyRepository;
        this.ledgerRepository = ledgerRepository;
    }

    /**
     * Verify that the agent-claimed amount matches DB truth: (unit_price * quantity).
     *
     * @return the verified total amount in paise
     * @throws PriceConflictException if the claimed amount doesn't match
     */
    public long verifyPriceAttestation(String productId, int quantity, long claimedAmountPaise) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Product not found: " + productId));

        long actualTotalPaise = product.getBasePricePaise() * quantity;

        if (claimedAmountPaise != actualTotalPaise) {
            log.warn("PRICE_DRIFT_DETECTED: product={} quantity={} claimed={} actual={}",
                    productId, quantity, claimedAmountPaise, actualTotalPaise);
            throw new PriceConflictException(claimedAmountPaise, actualTotalPaise);
        }

        // Verify stock availability
        if (product.getStockQuantity() < quantity) {
            throw new IllegalArgumentException(String.format(
                    "Insufficient stock for product %s: requested %d, available %d",
                    productId, quantity, product.getStockQuantity()));
        }

        log.info("PRICE_ATTESTED: product={} quantity={} verified_total={} paise",
                productId, quantity, actualTotalPaise);
        return actualTotalPaise;
    }

    /**
     * Enforce merchant spending policies:
     * 1. Single transaction limit
     * 2. Daily cumulative spend cap
     *
     * @throws PolicyViolationException if any policy is breached
     */
    public void enforceSpendPolicies(long amountPaise, String merchantId) {
        String resolvedMerchantId = (merchantId != null) ? merchantId : defaultMerchantId;

        MerchantSpendPolicy policy = policyRepository
                .findByMerchantIdAndIsActiveTrue(resolvedMerchantId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active spend policy found for merchant: " + resolvedMerchantId));

        // Check 1: Single transaction limit
        if (amountPaise > policy.getMaxSingleTxLimitPaise()) {
            throw new PolicyViolationException(policy.getId(), "SINGLE_TX_LIMIT_EXCEEDED",
                    String.format("Transaction amount %d paise exceeds single-tx limit of %d paise.",
                            amountPaise, policy.getMaxSingleTxLimitPaise()));
        }

        // Check 2: Daily cumulative spend cap
        OffsetDateTime startOfDay = LocalDate.now()
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC);

        long dailySpent = ledgerRepository.sumAmountByStateAndCreatedAtAfter(
                TransactionState.ORDER_CREATED, startOfDay);

        if ((dailySpent + amountPaise) > policy.getDailySpendCapPaise()) {
            throw new PolicyViolationException(policy.getId(), "DAILY_CAP_EXCEEDED",
                    String.format("Adding %d paise would exceed daily cap: spent=%d, cap=%d.",
                            amountPaise, dailySpent, policy.getDailySpendCapPaise()));
        }

        log.info("POLICY_GATE_PASSED: amount={} singleLimit={} dailySpent={}/{} merchant={}",
                amountPaise, policy.getMaxSingleTxLimitPaise(),
                dailySpent, policy.getDailySpendCapPaise(), resolvedMerchantId);
    }
}
