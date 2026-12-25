package io.github.gaarvv.payouts.payout;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code payouts.worker} in application.yml, where each one is explained. */
@ConfigurationProperties("payouts.worker")
public record WorkerProperties(boolean enabled, Duration pollInterval, Duration lease, Duration retryDelay,
                               int maxAttempts) {
}
