package com.example.salaryadvance.common;

public class BusinessRuleViolationException extends RuntimeException {

    public BusinessRuleViolationException(String detail) {
        super(detail);
    }
}
