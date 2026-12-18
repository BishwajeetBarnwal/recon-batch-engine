package com.bishwajeet.recon.model;

/** Raw CSV line, kept as strings so that validation and conversion happen in one place (the processor). */
public record CsvRow(String reference, String date, String amount, String currency, String detail) {
}
