package com.bishwajeet.recon.api;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/recon")
public class ReconController {

    private final ReconRunService runs;

    public ReconController(ReconRunService runs) {
        this.runs = runs;
    }

    /** Starts a run and returns 202 straight away; poll the Location for progress. */
    @PostMapping("/runs")
    public ResponseEntity<StartedRun> start(@Valid @RequestBody StartRunRequest request) throws Exception {
        JobExecution execution = runs.start(request.bankFile(), request.ledgerFile(), request.runDate());
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/recon/runs/" + execution.getId()))
                .body(new StartedRun(execution.getId(), execution.getStatus().name()));
    }

    @GetMapping("/runs/{executionId}")
    public ResponseEntity<ReconRunService.RunView> get(@PathVariable long executionId) {
        return ResponseEntity.of(runs.find(executionId));
    }

    @GetMapping("/runs/{executionId}/breaks")
    public ResponseEntity<List<ReconRunService.BreakView>> breaks(@PathVariable long executionId) {
        return runs.find(executionId)
                .map(run -> ResponseEntity.ok(runs.breaks(run.runId())))
                .orElse(ResponseEntity.notFound().build());
    }

    @ExceptionHandler(JobInstanceAlreadyCompleteException.class)
    ProblemDetail alreadyDone(JobInstanceAlreadyCompleteException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "These files were already reconciled for this date");
    }

    @ExceptionHandler(JobExecutionAlreadyRunningException.class)
    ProblemDetail running(JobExecutionAlreadyRunningException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This run is already in progress");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badInput(IllegalArgumentException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    public record StartRunRequest(@NotBlank String bankFile, @NotBlank String ledgerFile, @NotNull LocalDate runDate) {
    }

    public record StartedRun(long executionId, String status) {
    }
}
