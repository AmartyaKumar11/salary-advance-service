package com.example.salaryadvance.config;

import com.example.salaryadvance.observability.ManagementPort;
import com.example.salaryadvance.security.JwtAuthFilter;
import com.example.salaryadvance.security.ProblemAccessDeniedHandler;
import com.example.salaryadvance.security.ProblemAuthenticationEntryPoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final ProblemAuthenticationEntryPoint authenticationEntryPoint;
    private final ProblemAccessDeniedHandler accessDeniedHandler;
    private final boolean apiDocsPublic;
    private final ManagementPort managementPort;

    public SecurityConfig(
            JwtAuthFilter jwtAuthFilter,
            ProblemAuthenticationEntryPoint authenticationEntryPoint,
            ProblemAccessDeniedHandler accessDeniedHandler,
            Environment environment,
            ManagementPort managementPort) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.apiDocsPublic = environment.acceptsProfiles(Profiles.of("dev"));
        this.managementPort = managementPort;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable) // Stateless JWT API; no cookie session to forge.
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> {
                    // Separate actuator port (metrics profile): internal only, never published, so no JWT for scrapers.
                    auth.requestMatchers(managementPort::matches).permitAll();
                    // On the application port metrics are never served, whatever the exposure settings say.
                    auth.requestMatchers("/actuator/prometheus", "/actuator/prometheus/**").denyAll();
                    auth.requestMatchers("/api/auth/**").permitAll()
                            .requestMatchers("/actuator/health", "/actuator/info").permitAll();
                    if (apiDocsPublic) {
                        // Swagger UI is a dev aid only; outside dev these paths stay behind auth (and docs are disabled).
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.requestMatchers("/api/admin/**").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                            .anyRequest().authenticated();
                })
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
