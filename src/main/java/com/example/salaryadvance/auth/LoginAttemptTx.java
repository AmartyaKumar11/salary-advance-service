package com.example.salaryadvance.auth;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each method is its own transaction on purpose: {@link LoginThrottle} must read the count in a NEW transaction
 * after its insert commits, otherwise MySQL REPEATABLE READ would serve a stale snapshot.
 */
@Component
public class LoginAttemptTx {

    private final LoginAttemptRepository repository;

    public LoginAttemptTx(LoginAttemptRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<Instant> attemptTimes(String username, String ip, Instant since) {
        return repository.attemptTimesSince(username, ip, since);
    }

    @Transactional
    public Long reserve(String username, String ip, Instant now) {
        return repository.save(new LoginAttempt(username, ip, now)).getId();
    }

    @Transactional
    public void release(Long attemptId) {
        repository.deleteById(attemptId);
    }

    @Transactional
    public void clear(String username, String ip) {
        repository.deleteForKey(username, ip);
    }
}
