package com.example.salaryadvance.common;

public class InvalidStateTransitionException extends RuntimeException {

    public InvalidStateTransitionException(String detail) {
        super(detail);
    }
}
