package com.razorpay.agentpay.controller;

import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.service.AuditLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;

/**
 * Razorpay Webhook Controller.
 *
 * Receives payment.captured events from Razorpay and records
 * PAYMENT_CAPTURED state in the audit ledger.
 *
 * Webhook signature is verified using HMAC-SHA256 to prevent forgery.
 */
@RestController
@RequestMapping("/api/v1/webhook")
public class RazorpayWebhookController {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookController.class);

    private final AuditLedgerService auditLedgerService;

    @Value("${razorpay.webhook-secret}")
    private String webhookSecret;

    public RazorpayWebhookController(AuditLedgerService auditLedgerService) {
        this.auditLedgerService = auditLedgerService;
    }

    @PostMapping("/razorpay")
    public ResponseEntity<Map<String, String>> handleWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {

        log.info("WEBHOOK_RECEIVED: payload_length={}", payload.length());

        // Verify webhook signature (skip in test mode if no secret configured)
        if (webhookSecret != null && !webhookSecret.equals("webhook_placeholder")) {
            if (signature == null || !verifySignature(payload, signature)) {
                log.warn("WEBHOOK_SIGNATURE_INVALID");
                return ResponseEntity.badRequest()
                        .body(Map.of("status", "error", "message", "Invalid webhook signature"));
            }
        }

        try {
            // Parse the webhook payload (simplified — in production use Jackson)
            org.json.JSONObject json = new org.json.JSONObject(payload);
            String event = json.optString("event", "");

            if ("payment.captured".equals(event)) {
                org.json.JSONObject paymentEntity = json
                        .getJSONObject("payload")
                        .getJSONObject("payment")
                        .getJSONObject("entity");

                String razorpayOrderId = paymentEntity.optString("order_id", "");
                long amount = paymentEntity.optLong("amount", 0);
                org.json.JSONObject notes = paymentEntity.optJSONObject("notes");

                String agentId = (notes != null) ? notes.optString("agent_id", "UNKNOWN") : "UNKNOWN";
                String receipt = paymentEntity.optString("receipt",
                        "webhook_" + System.currentTimeMillis());

                log.info("PAYMENT_CAPTURED: order={} amount={} agent={}", razorpayOrderId, amount, agentId);

                auditLedgerService.appendEntry(
                        agentId, receipt, amount,
                        TransactionState.PAYMENT_CAPTURED,
                        razorpayOrderId,
                        "Payment captured via Razorpay webhook. Payment ID: " +
                        paymentEntity.optString("id", "unknown"));

                return ResponseEntity.ok(Map.of(
                        "status", "ok",
                        "message", "Payment captured and recorded in ledger"));
            }

            log.info("WEBHOOK_IGNORED: event={}", event);
            return ResponseEntity.ok(Map.of(
                    "status", "ok",
                    "message", "Event type not handled: " + event));

        } catch (Exception e) {
            log.error("WEBHOOK_PROCESSING_ERROR: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError()
                    .body(Map.of("status", "error", "message", "Webhook processing failed"));
        }
    }

    private boolean verifySignature(String payload, String signature) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);
            byte[] computedHash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String computedSignature = HexFormat.of().formatHex(computedHash);
            return computedSignature.equals(signature);
        } catch (Exception e) {
            log.error("Signature verification error: {}", e.getMessage());
            return false;
        }
    }
}
