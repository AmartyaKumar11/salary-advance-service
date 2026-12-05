package com.example.salaryadvance.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class GlobalExceptionHandlerLockTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void lockWaitTimeoutIsRetryableConflict() {
        assertRetryableConflict(handler.handlePessimisticLock(
                new CannotAcquireLockException("Lock wait timeout exceeded"), request()));
    }

    @Test
    void deadlockVictimIsRetryableConflict() {
        assertRetryableConflict(handler.handlePessimisticLock(
                new PessimisticLockingFailureException("Deadlock found when trying to get lock"), request()));
    }

    private static void assertRetryableConflict(ResponseEntity<ProblemDetail> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("Lock conflict");
        assertThat(body.getDetail()).contains("retry");
        assertThat(body.getInstance()).hasToString("/api/advances");
        // Driver messages (table names, SQL) must not leak to the client.
        assertThat(body.getDetail()).doesNotContain("Deadlock", "Lock wait");
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/api/advances");
    }
}
