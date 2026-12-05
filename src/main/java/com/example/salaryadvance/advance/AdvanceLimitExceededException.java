package com.example.salaryadvance.advance;

import com.example.salaryadvance.common.BusinessRuleViolationException;

/** The 40% limit rule specifically; still a 422 business-rule violation, but countable on its own. */
public class AdvanceLimitExceededException extends BusinessRuleViolationException {

    public AdvanceLimitExceededException(String message) {
        super(message);
    }
}
