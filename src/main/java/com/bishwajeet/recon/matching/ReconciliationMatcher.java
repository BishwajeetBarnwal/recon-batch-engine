package com.bishwajeet.recon.matching;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bishwajeet.recon.model.MatchStatus;
import com.bishwajeet.recon.model.ReconResult;
import com.bishwajeet.recon.model.Txn;

/**
 * Matches bank and ledger transactions by reference. Pure Java with no Spring, so the rules are
 * easy to unit test and to reason about. Runs in O(n) using hash maps.
 */
public class ReconciliationMatcher {

    private final int dateToleranceDays;

    public ReconciliationMatcher(int dateToleranceDays) {
        this.dateToleranceDays = dateToleranceDays;
    }

    public List<ReconResult> match(Collection<Txn> bank, Collection<Txn> ledger) {
        Map<String, List<Txn>> bankByRef = group(bank);
        Map<String, List<Txn>> ledgerByRef = group(ledger);
        List<ReconResult> results = new ArrayList<>();

        for (Map.Entry<String, List<Txn>> entry : bankByRef.entrySet()) {
            String ref = entry.getKey();
            List<Txn> bankSide = entry.getValue();
            List<Txn> ledgerSide = ledgerByRef.remove(ref);

            if (bankSide.size() > 1 || (ledgerSide != null && ledgerSide.size() > 1)) {
                results.add(new ReconResult(ref, MatchStatus.DUPLICATE_REFERENCE, bankSide.get(0).amount(),
                        ledgerSide == null ? null : ledgerSide.get(0).amount(),
                        "bank x" + bankSide.size() + ", ledger x" + (ledgerSide == null ? 0 : ledgerSide.size())));
                continue;
            }

            Txn b = bankSide.get(0);
            if (ledgerSide == null) {
                results.add(new ReconResult(ref, MatchStatus.MISSING_IN_LEDGER, b.amount(), null, b.detail()));
                continue;
            }
            results.add(compare(b, ledgerSide.get(0)));
        }

        // whatever is left in the ledger map never appeared on the bank statement
        for (Map.Entry<String, List<Txn>> entry : ledgerByRef.entrySet()) {
            List<Txn> ledgerSide = entry.getValue();
            MatchStatus status = ledgerSide.size() > 1 ? MatchStatus.DUPLICATE_REFERENCE : MatchStatus.MISSING_IN_BANK;
            results.add(new ReconResult(entry.getKey(), status, null, ledgerSide.get(0).amount(),
                    ledgerSide.get(0).detail()));
        }
        return results;
    }

    private ReconResult compare(Txn b, Txn l) {
        if (!b.currency().equals(l.currency()) || b.amount().compareTo(l.amount()) != 0) {
            String note = b.currency().equals(l.currency()) ? null : b.currency() + " vs " + l.currency();
            return new ReconResult(b.reference(), MatchStatus.AMOUNT_MISMATCH, b.amount(), l.amount(), note);
        }
        long days = Math.abs(ChronoUnit.DAYS.between(b.date(), l.date()));
        if (days > dateToleranceDays) {
            return new ReconResult(b.reference(), MatchStatus.DATE_MISMATCH, b.amount(), l.amount(),
                    days + " days apart");
        }
        return new ReconResult(b.reference(), MatchStatus.MATCHED, b.amount(), l.amount(), null);
    }

    private static Map<String, List<Txn>> group(Collection<Txn> txns) {
        Map<String, List<Txn>> map = new LinkedHashMap<>();
        for (Txn t : txns) {
            map.computeIfAbsent(t.reference(), k -> new ArrayList<>(1)).add(t);
        }
        return map;
    }
}
