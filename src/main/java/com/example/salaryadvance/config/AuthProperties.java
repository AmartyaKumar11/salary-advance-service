package com.example.salaryadvance.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Login throttling and refresh-token settings. Access-token lifetime stays in {@link JwtProperties}. */
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private int maxFailedLogins = 5;
    private long failedLoginWindowSeconds = 900;
    private int ipMaxRequests = 30;
    private long ipWindowSeconds = 60;
    private long refreshExpirationSeconds = 604800;
    private long cleanupRetentionSeconds = 86400;

    public int getMaxFailedLogins() {
        return maxFailedLogins;
    }

    public void setMaxFailedLogins(int maxFailedLogins) {
        this.maxFailedLogins = maxFailedLogins;
    }

    public long getFailedLoginWindowSeconds() {
        return failedLoginWindowSeconds;
    }

    public void setFailedLoginWindowSeconds(long failedLoginWindowSeconds) {
        this.failedLoginWindowSeconds = failedLoginWindowSeconds;
    }

    public int getIpMaxRequests() {
        return ipMaxRequests;
    }

    public void setIpMaxRequests(int ipMaxRequests) {
        this.ipMaxRequests = ipMaxRequests;
    }

    public long getIpWindowSeconds() {
        return ipWindowSeconds;
    }

    public void setIpWindowSeconds(long ipWindowSeconds) {
        this.ipWindowSeconds = ipWindowSeconds;
    }

    public long getRefreshExpirationSeconds() {
        return refreshExpirationSeconds;
    }

    public void setRefreshExpirationSeconds(long refreshExpirationSeconds) {
        this.refreshExpirationSeconds = refreshExpirationSeconds;
    }

    public long getCleanupRetentionSeconds() {
        return cleanupRetentionSeconds;
    }

    public void setCleanupRetentionSeconds(long cleanupRetentionSeconds) {
        this.cleanupRetentionSeconds = cleanupRetentionSeconds;
    }
}
