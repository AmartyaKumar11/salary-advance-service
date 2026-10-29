package com.example.salaryadvance.config;

import com.example.salaryadvance.partner.PartnerProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({JwtProperties.class, AdminProperties.class, PartnerProperties.class})
public class AppConfig {
}
