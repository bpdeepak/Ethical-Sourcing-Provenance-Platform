package com.ethicalsource.compliance.rules;

import com.ethicalsource.compliance.rules.RuleContext.CertificateScan;
import com.ethicalsource.compliance.rules.types.CertificateExpiring.WindowParams;
import com.ethicalsource.compliance.views.ViewQueries;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Daily scan for the certificate-expiry rules; each rule and certificate is recorded once, so reruns and replicas are safe. */
@Component
public class CertificateExpiryScan {

    private static final Logger log = LoggerFactory.getLogger(CertificateExpiryScan.class);

    private final RuleService rules;
    private final RuleEngine engine;
    private final ViewQueries views;
    private final TransactionTemplate tx;
    private final Clock clock;

    CertificateExpiryScan(RuleService rules, RuleEngine engine, ViewQueries views, TransactionTemplate tx,
            Clock clock) {
        this.rules = rules;
        this.engine = engine;
        this.views = views;
        this.tx = tx;
        this.clock = clock;
    }

    /** Evaluates every VALID certificate inside the widest enabled window; returns the violations recorded. */
    @Scheduled(cron = "${esp.compliance.expiry-scan.cron:0 0 6 * * *}", zone = "UTC")
    public int run() {
        var widest = rules.enabledFor(CertificateScan.class).stream()
                .mapToInt(r -> ((WindowParams) r.params()).withinDays()).max();
        if (widest.isEmpty()) {
            return 0;
        }
        var today = LocalDate.now(clock);
        var violations = 0;
        var failures = 0;
        for (var cert : views.certificatesExpiringBefore(today.plusDays(widest.getAsInt() + 1L))) {
            try {
                violations += tx.execute(status -> {
                    // An overlapping scan waits here, then sees what this one recorded
                    views.lockCertificate(cert.certificateId());
                    return engine.evaluate(new CertificateScan(cert, today), null).size();
                });
            } catch (RuntimeException e) {
                failures++;
                log.error("Expiry scan failed for certificate {}", cert.certificateId(), e);
            }
        }
        log.info("Expiry scan recorded {} violations, {} certificates failed", violations, failures);
        return violations;
    }
}
