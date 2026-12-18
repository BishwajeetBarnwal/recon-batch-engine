package com.bishwajeet.recon.batch;

import java.nio.file.Path;

import javax.sql.DataSource;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.validator.ValidationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.transaction.PlatformTransactionManager;

import com.bishwajeet.recon.ReconProperties;
import com.bishwajeet.recon.matching.ReconciliationMatcher;
import com.bishwajeet.recon.model.CsvRow;
import com.bishwajeet.recon.model.Txn;

/**
 * reconciliationJob
 * <pre>
 *  loadBankStatement ─▶ loadLedger ─▶ matchTransactions ─▶ writeBreakReport
 *  (chunked, skips)     (chunked)     (tasklet)            (tasklet, CSV)
 * </pre>
 * Job parameters: bankFile, ledgerFile, runDate (all identifying, so the same files for the same
 * date cannot be reconciled twice by accident). A failed run is restarted with the same parameters
 * and continues from the last committed chunk.
 */
@Configuration
public class ReconJobConfig {

    public static final String JOB_NAME = "reconciliationJob";

    private static final String[] COLUMNS = {"reference", "date", "amount", "currency", "detail"};

    private final ReconProperties props;

    public ReconJobConfig(ReconProperties props) {
        this.props = props;
    }

    @Bean
    Job reconciliationJob(JobRepository jobRepository, Step loadBankStatement, Step loadLedger,
                          Step matchTransactions, Step writeBreakReport) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(loadBankStatement)
                .next(loadLedger)
                .next(matchTransactions)
                .next(writeBreakReport)
                .build();
    }

    @Bean
    Step loadBankStatement(JobRepository jobRepository, PlatformTransactionManager tx,
                           FlatFileItemReader<CsvRow> bankReader, CsvRowProcessor bankProcessor,
                           DataSource dataSource, JdbcTemplate jdbc) {
        return loadStep("loadBankStatement", "BANK", "bank_transactions", jobRepository, tx,
                bankReader, bankProcessor, dataSource, jdbc);
    }

    @Bean
    Step loadLedger(JobRepository jobRepository, PlatformTransactionManager tx,
                    FlatFileItemReader<CsvRow> ledgerReader, CsvRowProcessor ledgerProcessor,
                    DataSource dataSource, JdbcTemplate jdbc) {
        return loadStep("loadLedger", "LEDGER", "ledger_transactions", jobRepository, tx,
                ledgerReader, ledgerProcessor, dataSource, jdbc);
    }

    private Step loadStep(String name, String source, String table, JobRepository jobRepository,
                          PlatformTransactionManager tx, FlatFileItemReader<CsvRow> reader,
                          CsvRowProcessor processor, DataSource dataSource, JdbcTemplate jdbc) {
        RejectRecorder rejects = new RejectRecorder(jdbc, source);
        return new StepBuilder(name, jobRepository)
                .<CsvRow, Txn>chunk(props.chunkSize(), tx)
                .reader(reader)
                .processor(processor)
                .writer(writer(dataSource, table))
                .faultTolerant()
                .skip(FlatFileParseException.class)
                .skip(ValidationException.class)
                .skipLimit(props.skipLimit())
                .listener((SkipListener<CsvRow, Txn>) rejects)
                .listener((StepExecutionListener) rejects)
                .build();
    }

    @Bean
    @StepScope
    FlatFileItemReader<CsvRow> bankReader(@Value("#{jobParameters['bankFile']}") String bankFile) {
        return reader("bankReader", bankFile);
    }

    @Bean
    @StepScope
    FlatFileItemReader<CsvRow> ledgerReader(@Value("#{jobParameters['ledgerFile']}") String ledgerFile) {
        return reader("ledgerReader", ledgerFile);
    }

    @Bean
    @StepScope
    CsvRowProcessor bankProcessor(@Value("#{stepExecution.jobExecution.jobInstance.instanceId}") Long runId) {
        return new CsvRowProcessor(runId);
    }

    @Bean
    @StepScope
    CsvRowProcessor ledgerProcessor(@Value("#{stepExecution.jobExecution.jobInstance.instanceId}") Long runId) {
        return new CsvRowProcessor(runId);
    }

    @Bean
    Step matchTransactions(JobRepository jobRepository, PlatformTransactionManager tx, JdbcTemplate jdbc) {
        return new StepBuilder("matchTransactions", jobRepository)
                .tasklet(new MatchTasklet(jdbc, new ReconciliationMatcher(props.dateToleranceDays())), tx)
                .build();
    }

    @Bean
    Step writeBreakReport(JobRepository jobRepository, PlatformTransactionManager tx, JdbcTemplate jdbc) {
        return new StepBuilder("writeBreakReport", jobRepository)
                .tasklet(new BreakReportTasklet(jdbc, Path.of(props.reportDir())), tx)
                .build();
    }

    private static FlatFileItemReader<CsvRow> reader(String name, String path) {
        return new FlatFileItemReaderBuilder<CsvRow>()
                .name(name)                         // name = key for restart state in the execution context
                .resource(new FileSystemResource(path))
                .linesToSkip(1)
                .delimited()
                .names(COLUMNS)
                .targetType(CsvRow.class)
                .build();
    }

    private static JdbcBatchItemWriter<Txn> writer(DataSource dataSource, String table) {
        JdbcBatchItemWriter<Txn> writer = new JdbcBatchItemWriterBuilder<Txn>()
                .dataSource(dataSource)
                .sql("insert into " + table + " (run_id, reference, txn_date, amount, currency, detail) "
                        + "values (:runId, :reference, :date, :amount, :currency, :detail)")
                .itemSqlParameterSourceProvider(t -> new MapSqlParameterSource()
                        .addValue("runId", t.runId())
                        .addValue("reference", t.reference())
                        .addValue("date", t.date())
                        .addValue("amount", t.amount())
                        .addValue("currency", t.currency())
                        .addValue("detail", t.detail()))
                .assertUpdates(true)
                .build();
        // not a Spring bean, so initialise it here (this switches the writer to named parameters)
        writer.afterPropertiesSet();
        return writer;
    }
}
