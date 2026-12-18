package com.bishwajeet.recon.batch;

import java.sql.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.bishwajeet.recon.matching.ReconciliationMatcher;
import com.bishwajeet.recon.model.MatchStatus;
import com.bishwajeet.recon.model.ReconResult;
import com.bishwajeet.recon.model.Txn;

/**
 * Loads both sides for this run, matches them and stores the results. Deleting earlier results
 * first makes the step safe to re-run after a failure.
 */
public class MatchTasklet implements Tasklet {

    private final JdbcTemplate jdbc;
    private final ReconciliationMatcher matcher;

    public MatchTasklet(JdbcTemplate jdbc, ReconciliationMatcher matcher) {
        this.jdbc = jdbc;
        this.matcher = matcher;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        long runId = chunkContext.getStepContext().getStepExecution().getJobExecution().getJobInstance().getInstanceId();

        List<Txn> bank = load("bank_transactions", runId);
        List<Txn> ledger = load("ledger_transactions", runId);
        List<ReconResult> results = matcher.match(bank, ledger);

        jdbc.update("delete from recon_results where run_id = ?", runId);
        jdbc.batchUpdate("insert into recon_results (run_id, reference, status, bank_amount, ledger_amount, difference, note) "
                        + "values (?, ?, ?, ?, ?, ?, ?)",
                results, 500, (ps, r) -> {
                    ps.setLong(1, runId);
                    ps.setString(2, r.reference());
                    ps.setString(3, r.status().name());
                    ps.setBigDecimal(4, r.bankAmount());
                    ps.setBigDecimal(5, r.ledgerAmount());
                    ps.setBigDecimal(6, r.difference());
                    ps.setString(7, r.note());
                });

        Map<MatchStatus, Integer> counts = new EnumMap<>(MatchStatus.class);
        results.forEach(r -> counts.merge(r.status(), 1, Integer::sum));
        ExecutionContext jobContext = chunkContext.getStepContext().getStepExecution().getJobExecution().getExecutionContext();
        for (MatchStatus status : MatchStatus.values()) {
            jobContext.putInt("count." + status.name(), counts.getOrDefault(status, 0));
        }
        contribution.incrementWriteCount(results.size());
        return RepeatStatus.FINISHED;
    }

    private List<Txn> load(String table, long runId) {
        RowMapper<Txn> mapper = (rs, i) -> {
            Date date = rs.getDate("txn_date");
            return new Txn(runId, rs.getString("reference"), date.toLocalDate(), rs.getBigDecimal("amount"),
                    rs.getString("currency"), rs.getString("detail"));
        };
        return jdbc.query("select reference, txn_date, amount, currency, detail from " + table + " where run_id = ?",
                mapper, runId);
    }
}
