package com.midland.bar.Bar.Alert;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The owner's morning summary (08:00 EAT). */
@Component
@RequiredArgsConstructor
@Slf4j
public class OwnerAlertJob {

    private final OwnerAlertService alerts;

    @Scheduled(cron = "0 0 8 * * *")
    public void morning() {
        try {
            int n = alerts.morningDigest();
            if (n > 0)
                log.info("Morning digest sent to {} branch(es)", n);
        } catch (Exception e) {
            log.warn("Morning digest failed: {}", e.getMessage());
        }
    }
}
