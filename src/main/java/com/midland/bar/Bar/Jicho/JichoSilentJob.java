package com.midland.bar.Bar.Jicho;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 5 minutes in working hours: a Jicho that went quiet is told to the bosses once. */
@Component
@RequiredArgsConstructor
public class JichoSilentJob {

    private final JichoService service;

    @Scheduled(cron = "0 0/5 7-22 * * *")
    public void run() {
        service.checkSilent();
    }
}
