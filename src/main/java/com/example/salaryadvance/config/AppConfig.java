package com.example.salaryadvance.config;

import com.example.salaryadvance.partner.PartnerProperties;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({JwtProperties.class, AdminProperties.class, PartnerProperties.class, AuthProperties.class})
public class AppConfig {

    // Injected wherever auth logic reads "now", so tests can substitute a controllable clock.
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
