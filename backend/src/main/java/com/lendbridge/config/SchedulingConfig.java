package com.lendbridge.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables @Scheduled jobs (due reminders, schedule status refresh, invitation expiry).
 * Can be disabled in tests with lendbridge.scheduling.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "lendbridge.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
