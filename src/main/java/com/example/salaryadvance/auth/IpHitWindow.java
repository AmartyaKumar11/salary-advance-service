package com.example.salaryadvance.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/** Fixed-window request counter. Rows are written only by the native upsert in {@link IpHitWindowRepository}. */
@Entity
@Table(name = "auth_ip_hits",
        uniqueConstraints = @UniqueConstraint(name = "uq_auth_ip_hits_window", columnNames = {"client_ip", "window_start"}))
public class IpHitWindow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_ip", nullable = false, length = 45)
    private String clientIp;

    @Column(name = "window_start", nullable = false)
    private Instant windowStart;

    @Column(nullable = false)
    private int hits;

    protected IpHitWindow() {
    }

    public Long getId() {
        return id;
    }

    public String getClientIp() {
        return clientIp;
    }

    public Instant getWindowStart() {
        return windowStart;
    }

    public int getHits() {
        return hits;
    }
}
