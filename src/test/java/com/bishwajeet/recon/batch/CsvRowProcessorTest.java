package com.bishwajeet.recon.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.batch.item.validator.ValidationException;

import com.bishwajeet.recon.model.CsvRow;
import com.bishwajeet.recon.model.Txn;

class CsvRowProcessorTest {

    private final CsvRowProcessor processor = new CsvRowProcessor(42);

    @Test
    void normalisesReferenceCurrencyAndAmount() {
        Txn txn = processor.process(new CsvRow(" pay-7 ", "2026-01-13", "1,200.50", "gbp", " Supplier "));

        assertThat(txn.runId()).isEqualTo(42);
        assertThat(txn.reference()).isEqualTo("PAY-7");
        assertThat(txn.date()).isEqualTo(LocalDate.of(2026, 1, 13));
        assertThat(txn.amount()).isEqualByComparingTo("1200.50");
        assertThat(txn.currency()).isEqualTo("GBP");
        assertThat(txn.detail()).isEqualTo("Supplier");
    }

    @Test
    void rejectsBadInput() {
        assertThatThrownBy(() -> processor.process(new CsvRow("", "2026-01-13", "1", "GBP", null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("reference");
        assertThatThrownBy(() -> processor.process(new CsvRow("A", "13/01/2026", "1", "GBP", null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("date");
        assertThatThrownBy(() -> processor.process(new CsvRow("A", "2026-01-13", "ten", "GBP", null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> processor.process(new CsvRow("A", "2026-01-13", "1.005", "GBP", null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("decimal");
        assertThatThrownBy(() -> processor.process(new CsvRow("A", "2026-01-13", "1", "POUNDS", null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("currency");
    }
}
