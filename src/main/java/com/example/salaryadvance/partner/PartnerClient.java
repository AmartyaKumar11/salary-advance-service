package com.example.salaryadvance.partner;

import java.math.BigDecimal;

public interface PartnerClient {

    PartnerOutcome disburse(String partnerReference, BigDecimal amount);

    PartnerOutcome lookup(String partnerReference);
}
