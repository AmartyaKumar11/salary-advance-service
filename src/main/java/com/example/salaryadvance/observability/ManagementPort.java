package com.example.salaryadvance.observability;

import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

/**
 * Remembers the port of the separate actuator server (metrics profile), as actually bound, so random ports in
 * tests work too. Without a separate management server nothing is recorded and no request ever matches.
 */
@Component
public class ManagementPort implements ApplicationListener<WebServerInitializedEvent> {

    private static final String MANAGEMENT_NAMESPACE = "management";

    private final AtomicInteger port = new AtomicInteger(-1);

    @Override
    public void onApplicationEvent(WebServerInitializedEvent event) {
        if (MANAGEMENT_NAMESPACE.equals(event.getApplicationContext().getServerNamespace())) {
            port.set(event.getWebServer().getPort());
        }
    }

    public boolean matches(HttpServletRequest request) {
        int managementPort = port.get();
        return managementPort > 0 && request.getLocalPort() == managementPort;
    }
}
