package com.razorpay.agentpay.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.agentpay.model.dto.NegotiateRequest;
import com.razorpay.agentpay.model.dto.NegotiationResponse;
import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.entity.Product;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.ProductRepository;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * HTTP x402 Dynamic Discount Negotiation Service (Pillar 1).
 *
 * Allows autonomous buyer agents to submit counter-bids for resources.
 * The service evaluates bids against the merchant's absolute margin floor:
 *   - bid >= floor → NEGOTIATION_ACCEPTED, create Razorpay order at discounted price
 *   - bid < floor  → NEGOTIATION_REJECTED, no order created
 */
@Service
public class AgentNegotiationService {

    private static final Logger log = LoggerFactory.getLogger(AgentNegotiationService.class);

    private final ProductRepository productRepository;
    private final AuditLedgerService auditLedgerService;
    private final PriceVerificationService priceVerificationService;
    private final RazorpayClient razorpayClient;

    @Value("${agentpay.merchant.currency:INR}")
    private String currency;

    public AgentNegotiationService(ProductRepository productRepository,
                                    AuditLedgerService auditLedgerService,
                                    PriceVerificationService priceVerificationService,
                                    RazorpayClient razorpayClient) {
        this.productRepository = productRepository;
        this.auditLedgerService = auditLedgerService;
        this.priceVerificationService = priceVerificationService;
        this.razorpayClient = razorpayClient;
    }

    /**
     * Get the x402 resource pricing envelope for a product.
     * Returns the base price, negotiation floor, and counter-offer schema.
     */
    public Product getResourcePricing(String resourceId) {
        return productRepository.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Resource not found: " + resourceId));
    }

    /**
     * Process a counter-bid from an autonomous buyer agent.
     */
    public NegotiationResponse processNegotiation(NegotiateRequest request) {
        Product product = productRepository.findById(request.getResourceId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Resource not found: " + request.getResourceId()));

        // Log negotiation initiation
        auditLedgerService.appendEntry(
                request.getAgentId(), request.getNegotiationId(),
                request.getOfferAmountPaise(),
                TransactionState.NEGOTIATION_INITIATED,
                null,
                String.format("Negotiation initiated: agent bid %d paise for %s (base: %d, floor: %d)",
                        request.getOfferAmountPaise(), product.getName(),
                        product.getBasePricePaise(), product.getMinMarginFloorPaise()));

        // Evaluate bid against merchant's margin floor
        if (request.getOfferAmountPaise() >= product.getMinMarginFloorPaise()) {
            return acceptNegotiation(request, product);
        } else {
            return rejectNegotiation(request, product);
        }
    }

    private NegotiationResponse acceptNegotiation(NegotiateRequest request, Product product) {
        log.info("NEGOTIATION_ACCEPTED: agent={} bid={} floor={} for {}",
                request.getAgentId(), request.getOfferAmountPaise(),
                product.getMinMarginFloorPaise(), product.getName());

        // Enforce spend policies on negotiated amount
        priceVerificationService.enforceSpendPolicies(
                request.getOfferAmountPaise(), null);

        // Create Razorpay order at discounted/negotiated price
        String razorpayOrderId;
        try {
            JSONObject orderRequest = new JSONObject();
            orderRequest.put("amount", request.getOfferAmountPaise());
            orderRequest.put("currency", currency);
            orderRequest.put("receipt", request.getNegotiationId());

            JSONObject notes = new JSONObject();
            notes.put("agent_id", request.getAgentId());
            notes.put("product_id", request.getResourceId());
            notes.put("negotiation_type", "x402_counter_bid");
            notes.put("original_price", product.getBasePricePaise());
            notes.put("negotiated_price", request.getOfferAmountPaise());
            notes.put("discount_paise", product.getBasePricePaise() - request.getOfferAmountPaise());
            notes.put("gateway", "AgentPay");
            notes.put("protocol", "HTTP_x402");
            orderRequest.put("notes", notes);

            Order order = razorpayClient.orders.create(orderRequest);
            razorpayOrderId = order.get("id");

            log.info("RAZORPAY_ORDER_CREATED (negotiated): {} amount={}", razorpayOrderId,
                    request.getOfferAmountPaise());

        } catch (RazorpayException e) {
            log.error("RAZORPAY_FAILURE during negotiation: {}", e.getMessage(), e);
            auditLedgerService.appendEntry(
                    request.getAgentId(), request.getNegotiationId(),
                    request.getOfferAmountPaise(),
                    TransactionState.GATEWAY_ERROR,
                    null, "Razorpay error during negotiation: " + e.getMessage());

            throw new RuntimeException("Payment gateway error during negotiation: " + e.getMessage(), e);
        }

        // Log acceptance and order creation
        AgentAuditLedger acceptEntry = auditLedgerService.appendEntry(
                request.getAgentId(), request.getNegotiationId(),
                request.getOfferAmountPaise(),
                TransactionState.NEGOTIATION_ACCEPTED,
                razorpayOrderId,
                String.format("Bid accepted at %d paise (discount: %d paise from base %d). Razorpay order: %s",
                        request.getOfferAmountPaise(),
                        product.getBasePricePaise() - request.getOfferAmountPaise(),
                        product.getBasePricePaise(),
                        razorpayOrderId));

        return NegotiationResponse.builder()
                .resourceId(request.getResourceId())
                .agentId(request.getAgentId())
                .negotiationId(request.getNegotiationId())
                .basePricePaise(product.getBasePricePaise())
                .offeredPricePaise(request.getOfferAmountPaise())
                .floorPricePaise(product.getMinMarginFloorPaise())
                .outcome(TransactionState.NEGOTIATION_ACCEPTED)
                .razorpayOrderId(razorpayOrderId)
                .message(String.format("Bid accepted! Discount of %d paise applied. Order created at %d paise.",
                        product.getBasePricePaise() - request.getOfferAmountPaise(),
                        request.getOfferAmountPaise()))
                .ledgerHash(acceptEntry.getCurrentHash())
                .timestamp(OffsetDateTime.now().toString())
                .build();
    }

    private NegotiationResponse rejectNegotiation(NegotiateRequest request, Product product) {
        log.info("NEGOTIATION_REJECTED: agent={} bid={} < floor={} for {}",
                request.getAgentId(), request.getOfferAmountPaise(),
                product.getMinMarginFloorPaise(), product.getName());

        AgentAuditLedger rejectEntry = auditLedgerService.appendEntry(
                request.getAgentId(), request.getNegotiationId(),
                request.getOfferAmountPaise(),
                TransactionState.NEGOTIATION_REJECTED,
                null,
                String.format("Bid rejected: %d paise is below merchant floor of %d paise",
                        request.getOfferAmountPaise(), product.getMinMarginFloorPaise()));

        return NegotiationResponse.builder()
                .resourceId(request.getResourceId())
                .agentId(request.getAgentId())
                .negotiationId(request.getNegotiationId())
                .basePricePaise(product.getBasePricePaise())
                .offeredPricePaise(request.getOfferAmountPaise())
                .floorPricePaise(product.getMinMarginFloorPaise())
                .outcome(TransactionState.NEGOTIATION_REJECTED)
                .razorpayOrderId(null)
                .message(String.format("Bid rejected. Your offer of %d paise is below the acceptable threshold. " +
                                "Please submit a higher counter-offer.",
                        request.getOfferAmountPaise()))
                .ledgerHash(rejectEntry.getCurrentHash())
                .timestamp(OffsetDateTime.now().toString())
                .build();
    }
}
