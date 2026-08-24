package com.razorpay.agentpay.controller;

import com.razorpay.agentpay.model.dto.AgentCheckoutRequest;
import com.razorpay.agentpay.model.dto.AgentCheckoutResponse;
import com.razorpay.agentpay.service.AgentCommerceGateService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Agent Checkout Controller (Pillars 2 + 3).
 *
 * Orchestrates the full checkout flow:
 * - Distributed lock acquisition
 * - Idempotency check
 * - Zero-trust price attestation
 * - Spend policy enforcement
 * - Razorpay order creation
 * - Cryptographic audit logging
 */
@RestController
@RequestMapping("/api/v1/agent")
public class AgentCheckoutController {

    private static final Logger log = LoggerFactory.getLogger(AgentCheckoutController.class);

    private final AgentCommerceGateService commerceGateService;

    public AgentCheckoutController(AgentCommerceGateService commerceGateService) {
        this.commerceGateService = commerceGateService;
    }

    @PostMapping("/checkout")
    public ResponseEntity<AgentCheckoutResponse> checkout(
            @Valid @RequestBody AgentCheckoutRequest request) {

        log.info("CHECKOUT_REQUEST: agent={} order={} product={} qty={} claimed={}",
                request.getAgentId(), request.getClientOrderId(),
                request.getProductId(), request.getQuantity(),
                request.getClaimedAmountPaise());

        AgentCheckoutResponse response = commerceGateService.processCheckout(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
}
