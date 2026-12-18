package com.bishwajeet.recon.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ReconController.class)
class ReconControllerTest {

    private static final String BODY =
            "{\"bankFile\":\"/data/bank.csv\",\"ledgerFile\":\"/data/ledger.csv\",\"runDate\":\"2026-01-15\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReconRunService runs;

    @Test
    void startReturns202WithLocation() throws Exception {
        JobExecution execution = new JobExecution(new JobInstance(3L, "reconciliationJob"), 7L, new JobParameters());
        when(runs.start(anyString(), anyString(), any())).thenReturn(execution);

        mvc.perform(post("/api/v1/recon/runs").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/recon/runs/7"))
                .andExpect(jsonPath("$.executionId").value(7));
    }

    @Test
    void sameRunTwiceIsConflict() throws Exception {
        when(runs.start(anyString(), anyString(), any())).thenThrow(new JobInstanceAlreadyCompleteException("done"));

        mvc.perform(post("/api/v1/recon/runs").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void missingFieldsAreBadRequest() throws Exception {
        mvc.perform(post("/api/v1/recon/runs").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownRunIsNotFound() throws Exception {
        when(runs.find(99L)).thenReturn(Optional.empty());

        mvc.perform(get("/api/v1/recon/runs/99")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/recon/runs/99/breaks")).andExpect(status().isNotFound());
    }
}
