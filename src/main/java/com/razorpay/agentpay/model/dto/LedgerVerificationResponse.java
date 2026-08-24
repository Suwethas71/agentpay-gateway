package com.razorpay.agentpay.model.dto;

import lombok.*;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LedgerVerificationResponse {

    private String agentId;

    /** Total number of ledger entries in the chain. */
    private Integer totalEntries;

    /** Whether the entire hash chain is mathematically valid. */
    private Boolean chainIntact;

    /** Index of the first broken link (null if chain is intact). */
    private Integer brokenAtIndex;

    /** Details of each verification step (optional, for debugging). */
    private List<LinkVerification> verificationDetails;

    /** Human-readable summary. */
    private String message;

    /** ISO-8601 timestamp of verification. */
    private String verifiedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class LinkVerification {
        private Long entryId;
        private String state;
        private String expectedHash;
        private String actualHash;
        private Boolean valid;
    }
}
