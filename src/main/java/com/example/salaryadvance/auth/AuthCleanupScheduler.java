package com.example.salaryadvance.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.auth.cleanup.enabled", havingValue = "true")
public class AuthCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(AuthCleanupScheduler.class);

    private final AuthCleanupTx cleanup;

    public AuthCleanupScheduler(AuthCleanupTx cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(cron = "${app.auth.cleanup.cron:0 15 * * * *}")
    public void purge() {
        log.info("Auth cleanup removed {} rows", cleanup.purge());
    }
}
