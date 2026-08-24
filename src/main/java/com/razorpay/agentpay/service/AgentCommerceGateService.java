package com.razorpay.agentpay.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.agentpay.exception.ConcurrentTransactionException;
import com.razorpay.agentpay.exception.PolicyViolationException;
import com.razorpay.agentpay.exception.PriceConflictException;
import com.razorpay.agentpay.model.dto.AgentCheckoutRequest;
import com.razorpay.agentpay.model.dto.AgentCheckoutResponse;
import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.AgentAuditLedgerRepository;
import org.json.JSONObject;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Core checkout orchestrator (Pillars 2 + 3).
 *
 * Execution flow:
 * 1. Acquire Redisson distributed lock on agent_id:client_order_id
 * 2. Check idempotency — return cached response if already processed
 * 3. Verify price attestation against ProductRepository (zero-trust)
 * 4. Validate against MerchantSpendPolicy (hard spending limits)
 * 5. Write INITIATED -> GATED to ledger
 * 6. Call razorpayClient.orders.create(...) with metadata notes
 * 7. Write ORDER_CREATED to ledger
 * 8. Release Redisson lock cleanly in finally block
 */
@Service
public class AgentCommerceGateService {

    private static final Logger log = LoggerFactory.getLogger(AgentCommerceGateService.class);

    private final RedissonClient redissonClient;
    private final PriceVerificationService priceVerificationService;
    private final AuditLedgerService auditLedgerService;
    private final AgentAuditLedgerRepository ledgerRepository;
    private final RazorpayClient razorpayClient;

    @Value("${agentpay.lock.wait-time-seconds:3}")
    private long lockWaitTimeSeconds;

    @Value("${agentpay.lock.lease-time-seconds:5}")
    private long lockLeaseTimeSeconds;

    @Value("${agentpay.merchant.currency:INR}")
    private String currency;

    public AgentCommerceGateService(RedissonClient redissonClient,
                                    PriceVerificationService priceVerificationService,
                                    AuditLedgerService auditLedgerService,
                                    AgentAuditLedgerRepository ledgerRepository,
                                    RazorpayClient razorpayClient) {
        this.redissonClient = redissonClient;
        this.priceVerificationService = priceVerificationService;
        this.auditLedgerService = auditLedgerService;
        this.ledgerRepository = ledgerRepository;
        this.razorpayClient = razorpayClient;
    }

    /**
     * Process an agent checkout request with full concurrency protection,
     * price attestation, policy enforcement, and audit logging.
     */
    public AgentCheckoutResponse processCheckout(AgentCheckoutRequest request) {
        String lockKey = "lock:agent:order:" + request.getAgentId() + ":" + request.getClientOrderId();
        RLock lock = redissonClient.getLock(lockKey);

        try {
            // ── Step 1: Acquire distributed lock ──
            boolean acquired = lock.tryLock(lockWaitTimeSeconds, lockLeaseTimeSeconds, TimeUnit.SECONDS);
            if (!acquired) {
                log.warn("LOCK_CONTENTION: Could not acquire lock for {}", lockKey);
                throw new ConcurrentTransactionException(
                        request.getAgentId(), request.getClientOrderId());
            }

            log.info("LOCK_ACQUIRED: {}", lockKey);

            // ── Step 2: Idempotency check ──
            Optional<AgentAuditLedger> existingOrder = ledgerRepository
                    .findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                            request.getAgentId(),
                            request.getClientOrderId(),
                            TransactionState.ORDER_CREATED);

            if (existingOrder.isPresent()) {
                AgentAuditLedger cached = existingOrder.get();
                log.info("IDEMPOTENT_HIT: Returning cached response for order {}",
                        request.getClientOrderId());
                return AgentCheckoutResponse.builder()
                        .agentId(cached.getAgentId())
                        .clientOrderId(cached.getClientOrderId())
                        .productId(request.getProductId())
                        .quantity(request.getQuantity())
                        .verifiedAmountPaise(cached.getAmountPaise())
                        .razorpayOrderId(cached.getRazorpayOrderId())
                        .state(TransactionState.ORDER_CREATED)
                        .ledgerHash(cached.getCurrentHash())
                        .message("Order already processed (idempotent response).")
                        .timestamp(cached.getCreatedAt().toString())
                        .build();
            }

            // ── Step 3: Zero-trust price attestation ──
            long verifiedAmount;
            try {
                verifiedAmount = priceVerificationService.verifyPriceAttestation(
                        request.getProductId(),
                        request.getQuantity(),
                        request.getClaimedAmountPaise());
            } catch (PriceConflictException e) {
                auditLedgerService.appendEntry(
                        request.getAgentId(), request.getClientOrderId(),
                        request.getClaimedAmountPaise(),
                        TransactionState.FAILED_PRICE_CONFLICT,
                        null, e.getMessage());
                throw e;
            }

            // ── Step 4: Enforce spend policies ──
            try {
                priceVerificationService.enforceSpendPolicies(verifiedAmount, request.getMerchantId());
            } catch (PolicyViolationException e) {
                auditLedgerService.appendEntry(
                        request.getAgentId(), request.getClientOrderId(),
                        verifiedAmount,
                        TransactionState.FAILED_POLICY_VIOLATION,
                        null, e.getMessage());
                throw e;
            }

            // ── Step 5: Write INITIATED to ledger ──
            auditLedgerService.appendEntry(
                    request.getAgentId(), request.getClientOrderId(),
                    verifiedAmount, TransactionState.INITIATED,
                    null, "Checkout initiated. Price attested, policies verified.");

            // ── Step 5b: Write GATED to ledger ──
            auditLedgerService.appendEntry(
                    request.getAgentId(), request.getClientOrderId(),
                    verifiedAmount, TransactionState.GATED,
                    null, "All pre-flight checks passed. Creating Razorpay order.");

            // ── Step 6: Create Razorpay order ──
            String razorpayOrderId;
            try {
                JSONObject orderRequest = new JSONObject();
                orderRequest.put("amount", verifiedAmount);
                orderRequest.put("currency", currency);
                orderRequest.put("receipt", request.getClientOrderId());

                JSONObject notes = new JSONObject();
                notes.put("agent_id", request.getAgentId());
                notes.put("product_id", request.getProductId());
                notes.put("quantity", request.getQuantity());
                notes.put("gateway", "AgentPay");
                notes.put("protocol", "AP2");
                orderRequest.put("notes", notes);

                Order order = razorpayClient.orders.create(orderRequest);
                razorpayOrderId = order.get("id");

                log.info("RAZORPAY_ORDER_CREATED: {} for agent={} amount={}",
                        razorpayOrderId, request.getAgentId(), verifiedAmount);

            } catch (RazorpayException e) {
                log.error("RAZORPAY_FAILURE: {}", e.getMessage(), e);
                auditLedgerService.appendEntry(
                        request.getAgentId(), request.getClientOrderId(),
                        verifiedAmount, TransactionState.GATEWAY_ERROR,
                        null, "Razorpay API error: " + e.getMessage());
                throw new RuntimeException("Payment gateway error: " + e.getMessage(), e);
            }

            // ── Step 7: Write ORDER_CREATED to ledger ──
            AgentAuditLedger orderEntry = auditLedgerService.appendEntry(
                    request.getAgentId(), request.getClientOrderId(),
                    verifiedAmount, TransactionState.ORDER_CREATED,
                    razorpayOrderId,
                    "Razorpay order created successfully: " + razorpayOrderId);

            // ── Step 8: Return response ──
            return AgentCheckoutResponse.builder()
                    .agentId(request.getAgentId())
                    .clientOrderId(request.getClientOrderId())
                    .productId(request.getProductId())
                    .quantity(request.getQuantity())
                    .verifiedAmountPaise(verifiedAmount)
                    .razorpayOrderId(razorpayOrderId)
                    .state(TransactionState.ORDER_CREATED)
                    .ledgerHash(orderEntry.getCurrentHash())
                    .message("Order created successfully. Amount verified against DB truth.")
                    .timestamp(OffsetDateTime.now().toString())
                    .build();

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConcurrentTransactionException(
                    request.getAgentId(), request.getClientOrderId());
        } finally {
            // ── Always release the lock cleanly ──
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
                log.info("LOCK_RELEASED: {}", lockKey);
            }
        }
    }
}
