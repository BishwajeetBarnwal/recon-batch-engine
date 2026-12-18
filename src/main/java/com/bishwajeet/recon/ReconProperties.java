package com.bishwajeet.recon;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param chunkSize         rows per transaction when loading files
 * @param skipLimit         malformed rows tolerated per file before the step fails
 * @param dateToleranceDays a bank value date may differ from the ledger booking date by this many days
 * @param reportDir         where break reports are written
 */
@ConfigurationProperties(prefix = "recon")
public record ReconProperties(
        @DefaultValue("500") int chunkSize,
        @DefaultValue("100") int skipLimit,
        @DefaultValue("2") int dateToleranceDays,
        @DefaultValue("./reports") String reportDir) {
}
