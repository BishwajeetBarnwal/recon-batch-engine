package com.bishwajeet.recon.batch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.validator.ValidationException;

import com.bishwajeet.recon.model.CsvRow;
import com.bishwajeet.recon.model.Txn;

/**
 * Validates and normalises one CSV row. Anything invalid throws a ValidationException, which the
 * fault-tolerant step counts as a skip and records as a reject instead of failing the whole file.
 */
public class CsvRowProcessor implements ItemProcessor<CsvRow, Txn> {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private final long runId;

    public CsvRowProcessor(long runId) {
        this.runId = runId;
    }

    @Override
    public Txn process(CsvRow row) {
        String reference = trim(row.reference()).toUpperCase(Locale.ROOT);
        if (reference.isEmpty()) {
            throw new ValidationException("missing reference");
        }

        LocalDate date;
        try {
            date = LocalDate.parse(trim(row.date()));
        } catch (DateTimeParseException e) {
            throw new ValidationException("bad date '" + row.date() + "' for " + reference);
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(trim(row.amount()).replace(",", ""));
        } catch (NumberFormatException e) {
            throw new ValidationException("bad amount '" + row.amount() + "' for " + reference);
        }
        if (amount.scale() > 2) {
            throw new ValidationException("more than 2 decimal places for " + reference);
        }

        String currency = trim(row.currency()).toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(currency).matches()) {
            throw new ValidationException("bad currency '" + row.currency() + "' for " + reference);
        }
        return new Txn(runId, reference, date, amount, currency, trim(row.detail()));
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
