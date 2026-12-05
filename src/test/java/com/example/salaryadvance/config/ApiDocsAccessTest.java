package com.example.salaryadvance.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

class ApiDocsAccessTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class OutsideDev {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void apiDocsRequireAuthentication() throws Exception {
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
            mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
        }
    }

    // "test" after "dev" so the H2 datasource, fixed JWT secret and disabled admin seed override dev values.
    @Nested
    @SpringBootTest(properties = {
        "logging.level.org.hibernate.SQL=INFO",
        "logging.level.com.example.salaryadvance=INFO",
        "spring.jpa.show-sql=false"
    })
    @AutoConfigureMockMvc
    @ActiveProfiles({"dev", "test"})
    class InDev {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void apiDocsArePublicAndDocumentBearerJwt() throws Exception {
            mockMvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.type").value("http"))
                    .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.scheme").value("bearer"))
                    .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.bearerFormat").value("JWT"))
                    .andExpect(jsonPath("$.paths['/api/advances']").exists());
        }
    }
}
