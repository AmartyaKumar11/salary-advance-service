package com.example.salaryadvance.partner;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.springframework.stereotype.Component;

@Component
public class SimulatedPartnerClient implements PartnerClient {

    private final PartnerProperties properties;
    private final Map<String, PartnerOutcome> outcomesByReference = new ConcurrentHashMap<>();
    private final RandomGenerator random;

    public SimulatedPartnerClient(PartnerProperties properties) {
        this.properties = properties;
        this.random = RandomGeneratorFactory.of("L64X128MixRandom").create(properties.getSeed());
    }

    @Override
    public PartnerOutcome disburse(String partnerReference, BigDecimal amount) {
        return outcomesByReference.computeIfAbsent(partnerReference, ref -> nextOutcome());
    }

    @Override
    public PartnerOutcome lookup(String partnerReference) {
        PartnerOutcome existing = outcomesByReference.get(partnerReference);
        if (existing == null) {
            throw new IllegalArgumentException("Unknown partner reference: " + partnerReference);
        }
        // TIMEOUT is not a final bank answer — reconcile must settle SUCCESS or FAILURE.
        if (existing == PartnerOutcome.TIMEOUT) {
            PartnerOutcome settled = settleAfterTimeout();
            outcomesByReference.put(partnerReference, settled);
            return settled;
        }
        return existing;
    }

    private PartnerOutcome nextOutcome() {
        double roll = random.nextDouble();
        if (roll < properties.getTimeoutRate()) {
            return PartnerOutcome.TIMEOUT;
        }
        if (roll < properties.getTimeoutRate() + properties.getFailureRate()) {
            return PartnerOutcome.FAILURE;
        }
        return PartnerOutcome.SUCCESS;
    }

    private PartnerOutcome settleAfterTimeout() {
        // Final outcomes only; nested TIMEOUT would leave reconcile stuck forever.
        return random.nextDouble() < properties.getFailureRate()
                ? PartnerOutcome.FAILURE
                : PartnerOutcome.SUCCESS;
    }
}
