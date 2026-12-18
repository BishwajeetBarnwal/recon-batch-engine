package com.bishwajeet.recon.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.bishwajeet.recon.model.MatchStatus;
import com.bishwajeet.recon.model.ReconResult;
import com.bishwajeet.recon.model.Txn;

class ReconciliationMatcherTest {

    private final ReconciliationMatcher matcher = new ReconciliationMatcher(2);

    private static Txn txn(String ref, String date, String amount) {
        return txn(ref, date, amount, "GBP");
    }

    private static Txn txn(String ref, String date, String amount, String ccy) {
        return new Txn(1, ref, LocalDate.parse(date), new BigDecimal(amount), ccy, null);
    }

    private Map<String, ReconResult> run(List<Txn> bank, List<Txn> ledger) {
        return matcher.match(bank, ledger).stream()
                .collect(Collectors.toMap(ReconResult::reference, Function.identity()));
    }

    @Test
    void exactMatchWithinDateTolerance() {
        var r = run(List.of(txn("A", "2026-01-10", "100.00")), List.of(txn("A", "2026-01-12", "100.0")));
        assertThat(r.get("A").status()).isEqualTo(MatchStatus.MATCHED);
        assertThat(r.get("A").difference()).isEqualByComparingTo("0");
    }

    @Test
    void amountMismatchReportsTheDifference() {
        var r = run(List.of(txn("A", "2026-01-10", "250.50")), List.of(txn("A", "2026-01-10", "250.00")));
        assertThat(r.get("A").status()).isEqualTo(MatchStatus.AMOUNT_MISMATCH);
        assertThat(r.get("A").difference()).isEqualByComparingTo("0.50");
    }

    @Test
    void currencyMismatchIsAnAmountMismatch() {
        var r = run(List.of(txn("A", "2026-01-10", "10", "EUR")), List.of(txn("A", "2026-01-10", "10", "GBP")));
        assertThat(r.get("A").status()).isEqualTo(MatchStatus.AMOUNT_MISMATCH);
        assertThat(r.get("A").note()).isEqualTo("EUR vs GBP");
    }

    @Test
    void datesOutsideToleranceAreFlagged() {
        var r = run(List.of(txn("A", "2026-01-10", "5")), List.of(txn("A", "2026-01-13", "5")));
        assertThat(r.get("A").status()).isEqualTo(MatchStatus.DATE_MISMATCH);
        assertThat(r.get("A").note()).isEqualTo("3 days apart");
    }

    @Test
    void oneSidedItemsAreReportedOnTheRightSide() {
        var r = run(List.of(txn("ONLY-BANK", "2026-01-10", "1")), List.of(txn("ONLY-LEDGER", "2026-01-10", "2")));
        assertThat(r.get("ONLY-BANK").status()).isEqualTo(MatchStatus.MISSING_IN_LEDGER);
        assertThat(r.get("ONLY-LEDGER").status()).isEqualTo(MatchStatus.MISSING_IN_BANK);
        assertThat(r.get("ONLY-LEDGER").difference()).isNull();
    }

    @Test
    void duplicateReferencesAreNotAutoMatched() {
        var r = run(List.of(txn("D", "2026-01-10", "1"), txn("D", "2026-01-10", "1")),
                List.of(txn("D", "2026-01-10", "1")));
        assertThat(r).hasSize(1);
        assertThat(r.get("D").status()).isEqualTo(MatchStatus.DUPLICATE_REFERENCE);
        assertThat(r.get("D").note()).isEqualTo("bank x2, ledger x1");
    }

    @Test
    void duplicatesOnlyInTheLedgerAreAlsoFlagged() {
        var r = run(List.of(), List.of(txn("D", "2026-01-10", "1"), txn("D", "2026-01-11", "1")));
        assertThat(r.get("D").status()).isEqualTo(MatchStatus.DUPLICATE_REFERENCE);
    }
}
