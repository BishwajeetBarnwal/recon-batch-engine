package com.bishwajeet.recon.batch;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/** Writes all unmatched items ("breaks") to a CSV that an operations team can work through. */
public class BreakReportTasklet implements Tasklet {

    private final JdbcTemplate jdbc;
    private final Path reportDir;

    public BreakReportTasklet(JdbcTemplate jdbc, Path reportDir) {
        this.jdbc = jdbc;
        this.reportDir = reportDir;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        long runId = chunkContext.getStepContext().getStepExecution().getJobExecution().getJobInstance().getInstanceId();
        Files.createDirectories(reportDir);
        Path report = reportDir.resolve("recon-breaks-run-" + runId + ".csv");

        try (BufferedWriter out = Files.newBufferedWriter(report, StandardCharsets.UTF_8)) {
            out.write("reference,status,bank_amount,ledger_amount,difference,note");
            out.newLine();
            jdbc.query("select reference, status, bank_amount, ledger_amount, difference, note from recon_results "
                            + "where run_id = ? and status <> 'MATCHED' order by status, reference",
                    rs -> {
                        try {
                            out.write(String.join(",",
                                    csv(rs.getString("reference")),
                                    rs.getString("status"),
                                    num(rs.getBigDecimal("bank_amount")),
                                    num(rs.getBigDecimal("ledger_amount")),
                                    num(rs.getBigDecimal("difference")),
                                    csv(rs.getString("note"))));
                            out.newLine();
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }, runId);
        }

        chunkContext.getStepContext().getStepExecution().getJobExecution().getExecutionContext()
                .putString("reportFile", report.toAbsolutePath().toString());
        return RepeatStatus.FINISHED;
    }

    private static String num(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    /** Quotes a value if it contains a comma or quote, as RFC 4180 requires. */
    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
