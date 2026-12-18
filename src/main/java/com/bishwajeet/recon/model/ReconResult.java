package com.bishwajeet.recon.model;

import java.math.BigDecimal;

public record ReconResult(
        String reference,
        MatchStatus status,
        BigDecimal bankAmount,
        BigDecimal ledgerAmount,
        String note) {

    /** bank minus ledger; null when one side is missing */
    public BigDecimal difference() {
        if (bankAmount == null || ledgerAmount == null) {
            return null;
        }
        return bankAmount.subtract(ledgerAmount);
    }
}
