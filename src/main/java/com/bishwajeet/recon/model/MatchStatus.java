package com.bishwajeet.recon.model;

public enum MatchStatus {
    /** Same reference, amount and currency, dates within tolerance. */
    MATCHED,
    /** Same reference, different amount or currency. */
    AMOUNT_MISMATCH,
    /** Same reference and amount, but dates further apart than the tolerance. */
    DATE_MISMATCH,
    /** On the bank statement only. */
    MISSING_IN_LEDGER,
    /** In the ledger only. */
    MISSING_IN_BANK,
    /** Reference appears more than once on one side, so it cannot be matched automatically. */
    DUPLICATE_REFERENCE
}
