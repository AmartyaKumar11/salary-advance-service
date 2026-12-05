package com.example.salaryadvance.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

class PrometheusExposureTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class DefaultProfile {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void prometheusIsNotServed() throws Exception {
            mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        }
    }

    // management.server.port=0: random internal port, as the metrics profile would use 8081.
    @Nested
    @SpringBootTest(
            webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = "management.server.port=0")
    @AutoConfigureObservability(tracing = false) // tests disable metric export unless asked
    @ActiveProfiles({"test", "metrics"})
    class MetricsProfile {

        @LocalServerPort
        private int appPort;
        @LocalManagementPort
        private int managementPort;
        @Autowired
        private TestRestTemplate rest;

        @Test
        void servedOnManagementPortWithBusinessCounters() {
            assertThat(managementPort).isNotEqualTo(appPort);
            ResponseEntity<String> scrape = rest.getForEntity(
                    "http://localhost:" + managementPort + "/actuator/prometheus", String.class);

            assertThat(scrape.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(scrape.getBody())
                    .contains("salaryadvance_advances_creations_total")
                    .contains("salaryadvance_advances_replays_total")
                    .contains("salaryadvance_advances_limit_rejections_total")
                    .contains("salaryadvance_disbursement_outcomes_total{outcome=\"timeout\",stage=\"reconcile\"}");
        }

        @Test
        void neverServedOnApplicationPort() {
            ResponseEntity<String> attempt = rest.getForEntity(
                    "http://localhost:" + appPort + "/actuator/prometheus", String.class);

            assertThat(attempt.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(attempt.getBody()).doesNotContain("salaryadvance_");
        }
    }
}
