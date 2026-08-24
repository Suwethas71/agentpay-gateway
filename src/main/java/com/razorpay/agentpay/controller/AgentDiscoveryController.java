package com.razorpay.agentpay.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AP2 Agent Discovery Controller.
 *
 * Serves the well-known agent commerce manifest at:
 *   GET /.well-known/agent-commerce.json
 *
 * This allows autonomous AI agents to discover the gateway's
 * capabilities, pricing endpoints, and supported protocols.
 */
@RestController
public class AgentDiscoveryController {

    @GetMapping(value = "/.well-known/agent-commerce.json",
                produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> agentCommerceManifest() {

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema_version", "AP2-draft-01");
        manifest.put("gateway_name", "AgentPay Gateway");
        manifest.put("gateway_version", "1.0.0");
        manifest.put("description",
                "Autonomous, deterministic, and cryptographically verifiable " +
                "payment orchestration gateway for AI buyer agents.");

        // Supported protocols
        manifest.put("supported_protocols", List.of("AP2", "HTTP_x402", "NPCI_UAP"));

        // Capabilities
        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("price_attestation", true);
        capabilities.put("distributed_concurrency_lock", true);
        capabilities.put("cryptographic_audit_ledger", true);
        capabilities.put("dynamic_negotiation", true);
        capabilities.put("idempotent_checkout", true);
        manifest.put("capabilities", capabilities);

        // Endpoints
        Map<String, Object> endpoints = new LinkedHashMap<>();

        Map<String, String> checkout = new LinkedHashMap<>();
        checkout.put("url", "/api/v1/agent/checkout");
        checkout.put("method", "POST");
        checkout.put("description", "Zero-trust agent checkout with price attestation and policy enforcement.");
        endpoints.put("checkout", checkout);

        Map<String, String> resource = new LinkedHashMap<>();
        resource.put("url", "/api/v1/agent/x402/resource/{resourceId}");
        resource.put("method", "GET");
        resource.put("description", "HTTP 402 resource pricing with negotiation schema.");
        endpoints.put("x402_resource", resource);

        Map<String, String> negotiate = new LinkedHashMap<>();
        negotiate.put("url", "/api/v1/agent/x402/negotiate");
        negotiate.put("method", "POST");
        negotiate.put("description", "Submit a counter-bid for dynamic discount negotiation.");
        endpoints.put("x402_negotiate", negotiate);

        Map<String, String> audit = new LinkedHashMap<>();
        audit.put("url", "/api/v1/agent/audit/{agentId}");
        audit.put("method", "GET");
        audit.put("description", "Retrieve the cryptographic audit ledger for an agent.");
        endpoints.put("audit_ledger", audit);

        Map<String, String> verify = new LinkedHashMap<>();
        verify.put("url", "/api/v1/agent/audit/{agentId}/verify");
        verify.put("method", "GET");
        verify.put("description", "Verify the mathematical integrity of an agent's hash chain.");
        endpoints.put("audit_verify", verify);

        manifest.put("endpoints", endpoints);

        // Payment info
        Map<String, Object> payment = new LinkedHashMap<>();
        payment.put("provider", "Razorpay");
        payment.put("mode", "test");
        payment.put("currency", "INR");
        payment.put("amount_unit", "paise");
        manifest.put("payment", payment);

        return ResponseEntity.ok(manifest);
    }
}
