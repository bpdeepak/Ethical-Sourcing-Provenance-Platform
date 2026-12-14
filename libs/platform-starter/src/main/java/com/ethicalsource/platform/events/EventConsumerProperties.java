package com.ethicalsource.platform.events;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Retry policy for event consumers: {@code attempts} counts the first delivery. */
@ConfigurationProperties("esp.events")
public class EventConsumerProperties {

    private int attempts = 4;
    private final Backoff backoff = new Backoff();

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public Backoff getBackoff() {
        return backoff;
    }

    public static class Backoff {
        private Duration initial = Duration.ofSeconds(1);
        private double multiplier = 4;

        public Duration getInitial() {
            return initial;
        }

        public void setInitial(Duration initial) {
            this.initial = initial;
        }

        public double getMultiplier() {
            return multiplier;
        }

        public void setMultiplier(double multiplier) {
            this.multiplier = multiplier;
        }
    }
}
