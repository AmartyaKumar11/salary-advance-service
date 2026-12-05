package com.example.salaryadvance.advance;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Business counters for advance creation. Prometheus names: salaryadvance_advances_*_total. */
@Component
public class AdvanceMetrics {

    private final Counter created;
    private final Counter replays;
    private final Counter limitRejections;

    public AdvanceMetrics(MeterRegistry registry) {
        // Registered eagerly so dashboards show 0 instead of "no data" before the first event.
        // Not "...created": Prometheus/OpenMetrics reserves the _created suffix and would strip it.
        this.created = Counter.builder("salaryadvance.advances.creations")
                .description("New advances created (excludes idempotent replays)")
                .register(registry);
        this.replays = Counter.builder("salaryadvance.advances.replays")
                .description("Create requests answered from an existing advance with the same Idempotency-Key")
                .register(registry);
        this.limitRejections = Counter.builder("salaryadvance.advances.limit.rejections")
                .description("Create requests rejected because they would exceed 40% of monthly salary")
                .register(registry);
    }

    void created() {
        created.increment();
    }

    void replayed() {
        replays.increment();
    }

    void limitRejected() {
        limitRejections.increment();
    }
}
