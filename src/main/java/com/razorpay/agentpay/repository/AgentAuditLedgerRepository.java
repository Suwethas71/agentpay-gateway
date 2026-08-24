package com.razorpay.agentpay.repository;

import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.enums.TransactionState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface AgentAuditLedgerRepository extends JpaRepository<AgentAuditLedger, Long> {

    /**
     * Retrieve all ledger entries for an agent, ordered by creation time.
     * Used for hash chain verification.
     */
    List<AgentAuditLedger> findByAgentIdOrderByCreatedAtAsc(String agentId);

    /**
     * Get the most recent ledger entry for an agent.
     * Its currentHash becomes the previousHash of the next entry.
     */
    Optional<AgentAuditLedger> findTopByAgentIdOrderByCreatedAtDesc(String agentId);

    /**
     * Check if a client_order_id has already been processed (idempotency check).
     */
    Optional<AgentAuditLedger> findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
            String agentId, String clientOrderId, TransactionState state);

    /**
     * Sum of all amounts in ORDER_CREATED state for a given merchant's agents today.
     * Used to enforce daily_spend_cap_paise.
     */
    @Query("SELECT COALESCE(SUM(l.amountPaise), 0) FROM AgentAuditLedger l " +
           "WHERE l.state = :state AND l.createdAt >= :startOfDay")
    Long sumAmountByStateAndCreatedAtAfter(
            @Param("state") TransactionState state,
            @Param("startOfDay") OffsetDateTime startOfDay);

    /**
     * Retrieve all ledger entries for a specific client order.
     */
    List<AgentAuditLedger> findByClientOrderIdOrderByCreatedAtAsc(String clientOrderId);
}
