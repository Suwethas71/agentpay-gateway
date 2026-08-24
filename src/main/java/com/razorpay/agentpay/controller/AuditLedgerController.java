package com.razorpay.agentpay.controller;

import com.razorpay.agentpay.model.dto.LedgerVerificationResponse;
import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.service.AuditLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Audit Ledger Controller (Pillar 4).
 *
 * Provides endpoints for:
 * - Retrieving an agent's full audit trail
 * - Verifying the cryptographic hash chain integrity
 */
@RestController
@RequestMapping("/api/v1/agent/audit")
public class AuditLedgerController {

    private static final Logger log = LoggerFactory.getLogger(AuditLedgerController.class);

    private final AuditLedgerService auditLedgerService;

    public AuditLedgerController(AuditLedgerService auditLedgerService) {
        this.auditLedgerService = auditLedgerService;
    }

    /**
     * Retrieve the complete audit trail for an agent.
     */
    @GetMapping("/{agentId}")
    public ResponseEntity<Map<String, Object>> getAgentLedger(
            @PathVariable String agentId) {

        log.info("AUDIT_QUERY: agent={}", agentId);

        List<AgentAuditLedger> entries = auditLedgerService.getAgentLedger(agentId);

        List<Map<String, Object>> formattedEntries = entries.stream()
                .map(this::formatEntry)
                .collect(Collectors.toList());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("agent_id", agentId);
        response.put("total_entries", entries.size());
        response.put("ledger", formattedEntries);

        return ResponseEntity.ok(response);
    }

    /**
     * Verify the mathematical integrity of an agent's hash chain.
     * Walks every entry from genesis and recomputes all hashes.
     */
    @GetMapping("/{agentId}/verify")
    public ResponseEntity<LedgerVerificationResponse> verifyChain(
            @PathVariable String agentId) {

        log.info("CHAIN_VERIFICATION: agent={}", agentId);

        LedgerVerificationResponse verification = auditLedgerService.verifyChain(agentId);

        return ResponseEntity.ok(verification);
    }

    private Map<String, Object> formatEntry(AgentAuditLedger entry) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entry.getId());
        map.put("agent_id", entry.getAgentId());
        map.put("client_order_id", entry.getClientOrderId());
        map.put("amount_paise", entry.getAmountPaise());
        map.put("state", entry.getState().name());
        map.put("previous_hash", entry.getPreviousHash());
        map.put("current_hash", entry.getCurrentHash());
        if (entry.getRazorpayOrderId() != null) {
            map.put("razorpay_order_id", entry.getRazorpayOrderId());
        }
        if (entry.getLogDetail() != null) {
            map.put("log_detail", entry.getLogDetail());
        }
        map.put("created_at", entry.getCreatedAt().toString());
        return map;
    }
}
