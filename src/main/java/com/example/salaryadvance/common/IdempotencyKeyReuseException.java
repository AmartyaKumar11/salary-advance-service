package com.example.salaryadvance.common;

public class IdempotencyKeyReuseException extends RuntimeException {

    public IdempotencyKeyReuseException(String detail) {
        super(detail);
    }
}
