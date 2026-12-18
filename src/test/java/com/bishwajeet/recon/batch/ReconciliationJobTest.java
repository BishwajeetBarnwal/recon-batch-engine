package com.bishwajeet.recon.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs the whole job against the sample files in src/test/resources/data:
 * 9 bank rows (2 invalid) and 6 ledger rows, covering every match status.
 */
@SpringBatchTest
@SpringBootTest
@ActiveProfiles("test")
class ReconciliationJobTest {

    @Autowired
    private JobLauncherTestUtils jobLauncher;
    @Autowired
    private JdbcTemplate jdbc;

    private static JobParameters params(LocalDate runDate) throws Exception {
        return new JobParametersBuilder()
                .addString("bankFile", new ClassPathResource("data/bank.csv").getFile().getAbsolutePath())
                .addString("ledgerFile", new ClassPathResource("data/ledger.csv").getFile().getAbsolutePath())
                .addLocalDate("runDate", runDate)
                .toJobParameters();
    }

    @Test
    void reconcilesSampleFilesEndToEnd() throws Exception {
        JobExecution execution = jobLauncher.launchJob(params(LocalDate.of(2026, 1, 15)));
        long runId = execution.getJobInstance().getInstanceId();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        StepExecution bankStep = Steps.named(execution, "loadBankStatement");
        assertThat(bankStep.getReadCount()).isEqualTo(8);   // the bad-column row fails while reading
        assertThat(bankStep.getWriteCount()).isEqualTo(7);
        assertThat(bankStep.getSkipCount()).isEqualTo(2);    // wrong column count + bad date
        assertThat(Steps.named(execution, "loadLedger").getWriteCount()).isEqualTo(6);

        assertThat(countByStatus(runId)).containsExactlyInAnyOrderEntriesOf(Map.of(
                "MATCHED", 2,
                "AMOUNT_MISMATCH", 1,
                "DATE_MISMATCH", 1,
                "MISSING_IN_LEDGER", 1,
                "MISSING_IN_BANK", 1,
                "DUPLICATE_REFERENCE", 1));

        assertThat(jdbc.queryForObject("select count(*) from recon_rejects where run_id = ?", Integer.class, runId))
                .isEqualTo(2);
        assertThat(execution.getExecutionContext().getInt("count.MATCHED")).isEqualTo(2);

        Path report = Path.of(execution.getExecutionContext().getString("reportFile"));
        assertThat(report).exists();
        assertThat(Files.readAllLines(report))
                .hasSize(1 + 5)       // header + every non-matched item
                .anySatisfy(line -> assertThat(line).startsWith("PAY-002,AMOUNT_MISMATCH,250.50,250.00,0.50"));
    }

    @Test
    void theSameFilesForTheSameDateCannotRunTwice() throws Exception {
        JobParameters params = params(LocalDate.of(2026, 2, 1));
        assertThat(jobLauncher.launchJob(params).getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThatThrownBy(() -> jobLauncher.launchJob(params))
                .isInstanceOf(JobInstanceAlreadyCompleteException.class);
    }

    /**
     * Kept outside the test class: @SpringBatchTest treats any test-class method returning
     * StepExecution as a step-scope factory.
     */
    static final class Steps {
        private Steps() {
        }

        static StepExecution named(JobExecution execution, String name) {
            return execution.getStepExecutions().stream()
                    .filter(s -> s.getStepName().equals(name))
                    .findFirst().orElseThrow();
        }
    }

    private Map<String, Integer> countByStatus(long runId) {
        return jdbc.query("select status, count(*) as n from recon_results where run_id = ? group by status",
                rs -> {
                    Map<String, Integer> m = new java.util.HashMap<>();
                    while (rs.next()) {
                        m.put(rs.getString("status"), rs.getInt("n"));
                    }
                    return m;
                }, runId);
    }
}
