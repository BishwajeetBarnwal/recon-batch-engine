# Recon Batch Engine – Bank-to-Ledger Reconciliation with Spring Batch

![CI](https://github.com/BishwajeetBarnwal/recon-batch-engine/actions/workflows/ci.yml/badge.svg)
![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Batch](https://img.shields.io/badge/Spring%20Batch-5-brightgreen)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-blue)

Every day a bank sends a statement file and finance needs to know: does every movement on the
statement match what we booked in our ledger? This service answers that with a restartable
Spring Batch job and gives operations a list of **breaks** to investigate.

## The job

```mermaid
flowchart LR
    A[bank.csv] --> S1
    B[ledger.csv] --> S2
    S1["loadBankStatement<br/>chunk 500 · skip bad rows"] --> S2["loadLedger<br/>chunk 500 · skip bad rows"]
    S2 --> S3["matchTransactions<br/>tasklet · O(n) hash match"]
    S3 --> S4["writeBreakReport<br/>tasklet · CSV"]
    S1 -. rejects .-> R[(recon_rejects)]
    S2 -. rejects .-> R
    S3 --> RR[(recon_results)]
    S4 --> F[recon-breaks-run-N.csv]
```

| Status | Meaning |
|---|---|
| `MATCHED` | same reference, amount and currency; dates within ±2 days (configurable) |
| `AMOUNT_MISMATCH` | same reference, different amount or currency (difference is reported) |
| `DATE_MISMATCH` | same amount but value/booking dates too far apart |
| `MISSING_IN_LEDGER` | on the bank statement only |
| `MISSING_IN_BANK` | in the ledger only |
| `DUPLICATE_REFERENCE` | reference repeated on one side, needs a human |

## What it shows

- **Spring Batch 5** chunk processing with `FlatFileItemReader` → validating `ItemProcessor` → `JdbcBatchItemWriter`
- **Fault tolerance**: malformed lines and invalid values are skipped (up to a limit) and written to a
  rejects table instead of failing a million-row file because of one bad line
- **Restartability**: readers are named so their position is saved; a failed run restarted with the same
  parameters continues from the last committed chunk. The match step deletes its old output first, so it is safe to re-run
- **Idempotent runs**: file paths and run date are identifying parameters, so the same reconciliation cannot run twice by accident (`409 Conflict`)
- **Async launch on virtual threads** from a REST API, with progress, step counts and results from the `JobExplorer`
- Matching rules in a **plain Java class** (no framework), fully unit tested
- Data normalisation: trimmed/upper-cased references, `1,200.00` style amounts, quoted CSV fields

## Tech stack

Java 21 · Spring Boot 3.5 · Spring Batch 5 · Spring JDBC · PostgreSQL · Flyway · JUnit 5 · Spring Batch Test · H2 (tests) · Docker · GitHub Actions

## Run it

```bash
docker compose up --build
```

Start a run with the sample files that ship in `sample-data/` (mounted into the container at `/data`):

```bash
curl -i -X POST localhost:8085/api/v1/recon/runs -H 'Content-Type: application/json' \
  -d '{"bankFile":"/data/bank.csv","ledgerFile":"/data/ledger.csv","runDate":"2026-01-15"}'
# 202 Accepted, Location: /api/v1/recon/runs/1

curl localhost:8085/api/v1/recon/runs/1          # status, per-step read/write/skip counts, result totals
curl localhost:8085/api/v1/recon/runs/1/breaks   # everything that did not match
```

Sample output of `/runs/1`:

```json
{
  "status": "COMPLETED",
  "results": { "MATCHED": 2, "AMOUNT_MISMATCH": 1, "DATE_MISMATCH": 1,
               "MISSING_IN_LEDGER": 1, "MISSING_IN_BANK": 1, "DUPLICATE_REFERENCE": 1 },
  "steps": [ { "name": "loadBankStatement", "read": 8, "written": 7, "skipped": 2 }, ... ],
  "reportFile": "/app/reports/recon-breaks-run-1.csv"
}
```

## Tests

```bash
mvn verify
```

- `ReconciliationMatcherTest` – every status, tolerance, currency, duplicates on either side
- `CsvRowProcessorTest` – normalisation and every validation rule
- `ReconciliationJobTest` – the full job on sample files: read/write/skip counts, results per status,
  rejects table, report contents, and a second run of the same files being refused
- `ReconControllerTest` – 202 + Location, 409 on duplicate run, 400, 404

## Scaling notes

- Matching is done in memory per run, which is fine for hundreds of thousands of rows. For tens of millions,
  move it into SQL (`FULL OUTER JOIN` on reference) or partition the step by reference hash.
- The load steps can be made parallel with a partitioned step or by running both loads in a `split` flow.
- Fuzzy matching (same amount, similar reference, close date) could be a second pass over the unmatched items.
