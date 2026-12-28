package com.smartdesk.service;

import com.smartdesk.rules.AutomationRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the time based rules (automations). Zendesk runs its automations hourly; this does the same by default.
 * Interval is configurable (smartdesk.automation.interval-ms) and the admin screen has a "Run now" button.
 */
@Component
public class AutomationScheduler {
    private static final Logger log = LoggerFactory.getLogger(AutomationScheduler.class);
    private final RuleService rules;

    public AutomationScheduler(RuleService rules) { this.rules = rules; }

    @Scheduled(initialDelayString = "${smartdesk.automation.initial-delay-ms:60000}", fixedDelayString = "${smartdesk.automation.interval-ms:3600000}")
    public void run() {
        try {
            AutomationRunner.Report r = rules.runAutomations(false);
            if (r.applied() > 0) log.info("automations: {} ticket(s) updated{}", r.applied(), r.truncated() ? " (limit reached, rest follows next run)" : "");
        } catch (Exception e) {
            log.warn("automation run failed", e);
        }
    }
}
