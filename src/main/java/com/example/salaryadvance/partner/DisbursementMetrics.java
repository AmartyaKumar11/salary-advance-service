package com.example.salaryadvance.partner;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Partner outcomes recorded after the result transaction commits.
 * Prometheus: salaryadvance_disbursement_outcomes_total{stage="disburse|reconcile",outcome="success|failure|timeout"}.
 */
@Component
public class DisbursementMetrics {

    enum Stage { DISBURSE, RECONCILE }

    private final Map<Stage, Map<PartnerOutcome, Counter>> counters = new EnumMap<>(Stage.class);

    public DisbursementMetrics(MeterRegistry registry) {
        for (Stage stage : Stage.values()) {
            Map<PartnerOutcome, Counter> byOutcome = new EnumMap<>(PartnerOutcome.class);
            for (PartnerOutcome outcome : PartnerOutcome.values()) {
                byOutcome.put(outcome, Counter.builder("salaryadvance.disbursement.outcomes")
                        .description("Bank partner answers applied to an advance")
                        .tag("stage", stage.name().toLowerCase(Locale.ROOT))
                        .tag("outcome", outcome.name().toLowerCase(Locale.ROOT))
                        .register(registry));
            }
            counters.put(stage, byOutcome);
        }
    }

    void record(Stage stage, PartnerOutcome outcome) {
        counters.get(stage).get(outcome).increment();
    }
}
