package com.bishwajeet.recon.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A normalised transaction from either side of the reconciliation.
 *
 * @param runId     job instance id, so several runs can share the tables
 * @param reference payment reference used as the matching key (trimmed, upper case)
 * @param date      value date (bank) or booking date (ledger)
 * @param detail    description (bank) or account (ledger)
 */
public record Txn(long runId, String reference, LocalDate date, BigDecimal amount, String currency, String detail) {
}
