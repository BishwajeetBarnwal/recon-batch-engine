package com.bishwajeet.recon.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.jdbc.core.JdbcTemplate;

import com.bishwajeet.recon.model.CsvRow;
import com.bishwajeet.recon.model.Txn;

/** Writes every skipped row to recon_rejects so operations can see and fix bad input. */
public class RejectRecorder implements SkipListener<CsvRow, Txn>, StepExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(RejectRecorder.class);

    private final JdbcTemplate jdbc;
    private final String source;
    private long runId;

    public RejectRecorder(JdbcTemplate jdbc, String source) {
        this.jdbc = jdbc;
        this.source = source;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        this.runId = stepExecution.getJobExecution().getJobInstance().getInstanceId();
    }

    @Override
    public void onSkipInRead(Throwable t) {
        record(null, t.getMessage());
    }

    @Override
    public void onSkipInProcess(CsvRow item, Throwable t) {
        record(item.reference(), t.getMessage());
    }

    private void record(String reference, String reason) {
        String trimmed = reason == null ? "unknown" : reason.length() > 500 ? reason.substring(0, 500) : reason;
        log.warn("Rejected {} row {}: {}", source, reference, trimmed);
        jdbc.update("insert into recon_rejects (run_id, source, reference, reason) values (?, ?, ?, ?)",
                runId, source, reference, trimmed);
    }
}
