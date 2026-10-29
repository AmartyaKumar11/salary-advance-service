package com.example.salaryadvance.common;

/** Resource conflict such as duplicate email (HTTP 409). */
public class ConflictException extends RuntimeException {

    public ConflictException(String detail) {
        super(detail);
    }
}
