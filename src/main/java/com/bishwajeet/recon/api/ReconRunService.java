package com.bishwajeet.recon.api;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.bishwajeet.recon.model.MatchStatus;

/**
 * Starts reconciliation runs in the background (a virtual thread per run) and reports on them.
 * The async launcher is created here rather than as a bean, so the job keeps Spring Boot's default
 * synchronous launcher for tests and command-line use.
 */
@Service
public class ReconRunService {

    private final Job job;
    private final JobExplorer jobExplorer;
    private final JdbcTemplate jdbc;
    private final TaskExecutorJobLauncher asyncLauncher;

    public ReconRunService(Job job, JobRepository jobRepository, JobExplorer jobExplorer, JdbcTemplate jdbc)
            throws Exception {
        this.job = job;
        this.jobExplorer = jobExplorer;
        this.jdbc = jdbc;
        this.asyncLauncher = new TaskExecutorJobLauncher();
        this.asyncLauncher.setJobRepository(jobRepository);
        this.asyncLauncher.setTaskExecutor(new VirtualThreadTaskExecutor("recon-"));
        this.asyncLauncher.afterPropertiesSet();
    }

    public JobExecution start(String bankFile, String ledgerFile, LocalDate runDate) throws Exception {
        for (String file : List.of(bankFile, ledgerFile)) {
            if (!Files.isReadable(Path.of(file))) {
                throw new IllegalArgumentException("File not readable: " + file);
            }
        }
        JobParameters params = new JobParametersBuilder()
                .addString("bankFile", bankFile)
                .addString("ledgerFile", ledgerFile)
                .addLocalDate("runDate", runDate)
                .toJobParameters();
        return asyncLauncher.run(job, params);
    }

    public Optional<RunView> find(long executionId) {
        JobExecution execution = jobExplorer.getJobExecution(executionId);
        if (execution == null) {
            return Optional.empty();
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (MatchStatus status : MatchStatus.values()) {
            String key = "count." + status.name();
            if (execution.getExecutionContext().containsKey(key)) {
                counts.put(status.name(), execution.getExecutionContext().getInt(key));
            }
        }
        List<StepView> steps = execution.getStepExecutions().stream().map(StepView::of).toList();
        String report = execution.getExecutionContext().containsKey("reportFile")
                ? execution.getExecutionContext().getString("reportFile") : null;
        return Optional.of(new RunView(execution.getId(), execution.getJobInstance().getInstanceId(),
                execution.getStatus(), execution.getStartTime(), execution.getEndTime(), counts, steps, report));
    }

    public List<BreakView> breaks(long runId) {
        return jdbc.query("select reference, status, bank_amount, ledger_amount, difference, note from recon_results "
                        + "where run_id = ? and status <> 'MATCHED' order by status, reference",
                (rs, i) -> new BreakView(rs.getString("reference"), MatchStatus.valueOf(rs.getString("status")),
                        rs.getBigDecimal("bank_amount"), rs.getBigDecimal("ledger_amount"),
                        rs.getBigDecimal("difference"), rs.getString("note")),
                runId);
    }

    public record RunView(long executionId, long runId, BatchStatus status, LocalDateTime startTime,
                          LocalDateTime endTime, Map<String, Integer> results, List<StepView> steps,
                          String reportFile) {
    }

    public record StepView(String name, BatchStatus status, long read, long written, long skipped) {
        static StepView of(StepExecution s) {
            return new StepView(s.getStepName(), s.getStatus(), s.getReadCount(), s.getWriteCount(),
                    s.getSkipCount());
        }
    }

    public record BreakView(String reference, MatchStatus status, BigDecimal bankAmount, BigDecimal ledgerAmount,
                            BigDecimal difference, String note) {
    }
}
