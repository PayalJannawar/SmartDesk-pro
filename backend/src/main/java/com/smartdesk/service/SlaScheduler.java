package com.smartdesk.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** SLA clock: re-scores every open ticket, reorders heaps, escalates breaches. */
@Component
@RequiredArgsConstructor
@Slf4j
public class SlaScheduler {
    private final SmartDeskEngine engine;

    @Scheduled(initialDelay = 5000, fixedDelay = 3000)
    public void run() {
        try {
            engine.tick();
        } catch (Exception e) {
            log.warn("SLA tick failed", e);
        }
    }
}
