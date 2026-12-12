package com.ethicalsource.supplier.certificate;

import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Marks lapsed VERIFIED certificates EXPIRED and emits one CertificateExpired each. */
@Component
@Transactional
public class CertificateExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(CertificateExpiryJob.class);

    private final CertificateRepository certificates;
    private final Clock clock;

    CertificateExpiryJob(CertificateRepository certificates, Clock clock) {
        this.certificates = certificates;
        this.clock = clock;
    }

    @Scheduled(cron = "${esp.certificates.expiry-cron:0 5 0 * * *}", zone = "UTC")
    public void run() {
        int expired = expireDue(LocalDate.now(clock));
        log.info("Certificate expiry run expired {} certificates", expired);
    }

    public int expireDue(LocalDate today) {
        var due = certificates.findByStatusAndValidToBefore(CertificateStatus.VERIFIED, today);
        due.forEach(c -> {
            c.expire();
            certificates.save(c);
        });
        return due.size();
    }
}
