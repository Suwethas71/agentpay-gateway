package com.razorpay.agentpay.service;

import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.dto.LedgerVerificationResponse;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.AgentAuditLedgerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Append-only cryptographic audit ledger service.
 *
 * Every state transition is recorded as a hash-chained entry:
 *   currentHash = SHA-256(previousHash + ":" + agentId + ":" + clientOrderId + ":" + amountPaise + ":" + state + ":" + createdAt)
 *
 * Genesis block uses: "0000000000000000000000000000000000000000000000000000000000000000"
 */
@Service
public class AuditLedgerService {

    private static final Logger log = LoggerFactory.getLogger(AuditLedgerService.class);

    /** 64-char zero hash for the genesis block. */
    public static final String GENESIS_HASH =
            "0000000000000000000000000000000000000000000000000000000000000000";

    private final AgentAuditLedgerRepository ledgerRepository;

    public AuditLedgerService(AgentAuditLedgerRepository ledgerRepository) {
        this.ledgerRepository = ledgerRepository;
    }

    /**
     * Append a new entry to the agent's audit chain.
     *
     * @param agentId         the autonomous agent identifier
     * @param clientOrderId   the idempotency key
     * @param amountPaise     the transaction amount in paise
     * @param state           the new state to record
     * @param razorpayOrderId optional Razorpay order ID
     * @param logDetail       optional human-readable log message
     * @return the persisted ledger entry with computed hash
     */
    @Transactional
    public AgentAuditLedger appendEntry(String agentId, String clientOrderId,
                                         long amountPaise, TransactionState state,
                                         String razorpayOrderId, String logDetail) {

        // Get the previous hash (genesis if first entry)
        String previousHash = ledgerRepository.findTopByAgentIdOrderByCreatedAtDesc(agentId)
                .map(AgentAuditLedger::getCurrentHash)
                .orElse(GENESIS_HASH);

        OffsetDateTime now = OffsetDateTime.now();

        // Compute the cryptographic hash for this entry using epoch millis to avoid DB truncation issues
        String timeStr = String.valueOf(now.toInstant().toEpochMilli());
        String currentHash = computeHash(previousHash, agentId, clientOrderId,
                amountPaise, state.name(), timeStr);

        AgentAuditLedger entry = AgentAuditLedger.builder()
                .agentId(agentId)
                .clientOrderId(clientOrderId)
                .amountPaise(amountPaise)
                .state(state)
                .previousHash(previousHash)
                .currentHash(currentHash)
                .razorpayOrderId(razorpayOrderId)
                .logDetail(logDetail)
                .createdAt(now)
                .build();

        AgentAuditLedger saved = ledgerRepository.save(entry);
        log.info("LEDGER [{}] agent={} order={} amount={} state={} hash={}...{}",
                saved.getId(), agentId, clientOrderId, amountPaise, state,
                currentHash.substring(0, 8), currentHash.substring(56));

        return saved;
    }

    /**
     * Verify the entire hash chain for an agent.
     * Re-computes every hash from genesis and asserts unbroken chaining.
     */
    @Transactional(readOnly = true)
    public LedgerVerificationResponse verifyChain(String agentId) {
        List<AgentAuditLedger> chain = ledgerRepository
                .findByAgentIdOrderByCreatedAtAsc(agentId);

        if (chain.isEmpty()) {
            return LedgerVerificationResponse.builder()
                    .agentId(agentId)
                    .totalEntries(0)
                    .chainIntact(true)
                    .message("No ledger entries found for this agent.")
                    .verifiedAt(OffsetDateTime.now().toString())
                    .build();
        }

        List<LedgerVerificationResponse.LinkVerification> details = new ArrayList<>();
        boolean chainIntact = true;
        Integer brokenAtIndex = null;
        String expectedPrevHash = GENESIS_HASH;

        for (int i = 0; i < chain.size(); i++) {
            AgentAuditLedger entry = chain.get(i);

            // 1. Verify the previous hash pointer
            boolean prevHashValid = expectedPrevHash.equals(entry.getPreviousHash());

            String timeStr = String.valueOf(entry.getCreatedAt().toInstant().toEpochMilli());
            
            // 2. Recompute the current hash and verify it matches
            String recomputedHash = computeHash(
                    entry.getPreviousHash(),
                    entry.getAgentId(),
                    entry.getClientOrderId(),
                    entry.getAmountPaise(),
                    entry.getState().name(),
                    timeStr);

            boolean currentHashValid = recomputedHash.equals(entry.getCurrentHash());
            boolean linkValid = prevHashValid && currentHashValid;

            details.add(LedgerVerificationResponse.LinkVerification.builder()
                    .entryId(entry.getId())
                    .state(entry.getState().name())
                    .expectedHash(recomputedHash)
                    .actualHash(entry.getCurrentHash())
                    .valid(linkValid)
                    .build());

            if (!linkValid && chainIntact) {
                chainIntact = false;
                brokenAtIndex = i;
                log.error("CHAIN BREAK at index {} for agent {}: expected prev={}, got prev={}; " +
                          "recomputed={}, stored={}",
                        i, agentId, expectedPrevHash, entry.getPreviousHash(),
                        recomputedHash, entry.getCurrentHash());
            }

            // Advance the expected previous hash for the next entry
            expectedPrevHash = entry.getCurrentHash();
        }

        String message = chainIntact
                ? String.format("All %d ledger entries verified. Hash chain is mathematically intact.", chain.size())
                : String.format("INTEGRITY VIOLATION: Chain broken at entry index %d of %d.", brokenAtIndex, chain.size());

        return LedgerVerificationResponse.builder()
                .agentId(agentId)
                .totalEntries(chain.size())
                .chainIntact(chainIntact)
                .brokenAtIndex(brokenAtIndex)
                .verificationDetails(details)
                .message(message)
                .verifiedAt(OffsetDateTime.now().toString())
                .build();
    }

    /**
     * Retrieve all ledger entries for an agent, ordered chronologically.
     */
    @Transactional(readOnly = true)
    public List<AgentAuditLedger> getAgentLedger(String agentId) {
        return ledgerRepository.findByAgentIdOrderByCreatedAtAsc(agentId);
    }

    /**
     * Compute SHA-256(previousHash + ":" + agentId + ":" + clientOrderId + ":" + amountPaise + ":" + state + ":" + createdAt)
     */
    public String computeHash(String previousHash, String agentId,
                               String clientOrderId, long amountPaise,
                               String state, String createdAt) {
        String input = previousHash + ":" + agentId + ":" + clientOrderId + ":"
                + amountPaise + ":" + state + ":" + createdAt;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is guaranteed to be available in every JVM
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
}
