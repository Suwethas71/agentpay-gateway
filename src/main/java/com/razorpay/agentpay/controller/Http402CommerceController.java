package com.razorpay.agentpay.controller;

import com.razorpay.agentpay.model.dto.NegotiateRequest;
import com.razorpay.agentpay.model.dto.NegotiationResponse;
import com.razorpay.agentpay.model.entity.Product;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.service.AgentNegotiationService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HTTP 402 Dynamic Discount Negotiator (Pillar 1).
 *
 * Implements RFC-compliant HTTP x402 payment-required negotiation:
 *   GET  /api/v1/agent/x402/resource/{resourceId} → 402 Payment Required
 *   POST /api/v1/agent/x402/negotiate             → Process counter-bid
 */
@RestController
@RequestMapping("/api/v1/agent/x402")
public class Http402CommerceController {

    private static final Logger log = LoggerFactory.getLogger(Http402CommerceController.class);

    private final AgentNegotiationService negotiationService;

    public Http402CommerceController(AgentNegotiationService negotiationService) {
        this.negotiationService = negotiationService;
    }

    /**
     * Returns HTTP 402 Payment Required with pricing envelope.
     * The response includes base price, negotiation floor, and counter-offer schema
     * so autonomous agents can programmatically negotiate.
     */
    @GetMapping("/resource/{resourceId}")
    public ResponseEntity<Map<String, Object>> getResourcePricing(
            @PathVariable String resourceId) {

        log.info("x402 resource request: {}", resourceId);

        Product product = negotiationService.getResourcePricing(resourceId);

        // Build the x402 pricing envelope
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("resource_id", product.getId());
        body.put("resource_name", product.getName());
        body.put("base_price_paise", product.getBasePricePaise());
        body.put("min_negotiation_floor_paise", product.getMinMarginFloorPaise());
        body.put("currency", "INR");
        body.put("stock_available", product.getStockQuantity());

        // Counter-offer schema for the agent
        Map<String, Object> counterOfferSchema = new LinkedHashMap<>();
        counterOfferSchema.put("endpoint", "/api/v1/agent/x402/negotiate");
        counterOfferSchema.put("method", "POST");

        Map<String, String> requiredFields = new LinkedHashMap<>();
        requiredFields.put("agent_id", "string — your agent identifier");
        requiredFields.put("resource_id", "string — this resource's ID");
        requiredFields.put("offer_amount_paise", "integer — your counter-bid in paise (must be >= floor)");
        requiredFields.put("negotiation_id", "string — unique idempotency key for this negotiation");
        counterOfferSchema.put("required_fields", requiredFields);

        body.put("counter_offer_schema", counterOfferSchema);
        body.put("message", "Payment required. Submit a counter-offer at or above the negotiation floor.");

        // Set x402 headers
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Payment-Required", "true");
        headers.set("X-Price-Paise", String.valueOf(product.getBasePricePaise()));
        headers.set("X-Floor-Paise", String.valueOf(product.getMinMarginFloorPaise()));
        headers.set("X-Currency", "INR");
        headers.set("X-Protocol", "HTTP-x402");
        headers.set("X-Gateway", "AgentPay");

        return ResponseEntity
                .status(HttpStatus.PAYMENT_REQUIRED)
                .headers(headers)
                .body(body);
    }

    /**
     * Process a counter-bid from an autonomous buyer agent.
     * Returns 200 if accepted (with Razorpay order), 422 if rejected.
     */
    @PostMapping("/negotiate")
    public ResponseEntity<NegotiationResponse> negotiate(
            @Valid @RequestBody NegotiateRequest request) {

        log.info("x402 negotiation: agent={} resource={} bid={}",
                request.getAgentId(), request.getResourceId(), request.getOfferAmountPaise());

        NegotiationResponse response = negotiationService.processNegotiation(request);

        if (response.getOutcome() == TransactionState.NEGOTIATION_ACCEPTED) {
            return ResponseEntity.ok(response);
        } else {
            return ResponseEntity
                    .status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(response);
        }
    }
}
