package com.hms.config;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "hms")
public record AppProperties(Jwt jwt, RateLimit rateLimit, Seed seed, Billing billing) {

    public record Jwt(String secret, String issuer, Duration ttl) {
    }

    public record RateLimit(boolean enabled, int requestsPerWindow, Duration window) {
    }

    public record Seed(boolean enabled, String adminPassword) {
    }

    /** Tax rate as a fraction, for example 0.05 for 5 percent. */
    public record Billing(BigDecimal taxRate, String currency) {
    }
}
