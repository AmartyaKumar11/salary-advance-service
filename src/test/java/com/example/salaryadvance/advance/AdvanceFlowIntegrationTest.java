package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdvanceFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private String employeeToken;
    private String otherEmployeeToken;
    private String adminToken;
    private long employeeUserId;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        employeeUserId = register("emp-" + suffix + "@example.com", "password123");
        long otherUserId = register("other-" + suffix + "@example.com", "password123");
        employeeToken = login("emp-" + suffix + "@example.com", "password123");
        otherEmployeeToken = login("other-" + suffix + "@example.com", "password123");

        User admin = userRepository.save(new User(
                "admin-" + suffix + "@example.com",
                passwordEncoder.encode("password123"),
                Role.ADMIN,
                Instant.now()));
        adminToken = login(admin.getEmail(), "password123");

        MvcResult employerCreated = mockMvc.perform(post("/api/admin/employers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Acme-%s","payrollDay":15}
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long employerId = objectMapper.readTree(employerCreated.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/admin/employees")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":%d,"employerId":%d,"employeeCode":"C-%s","fullName":"Ada","monthlySalary":10000.00}
                                """.formatted(employeeUserId, employerId, suffix)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/admin/employees")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":%d,"employerId":%d,"employeeCode":"O-%s","fullName":"Other","monthlySalary":10000.00}
                                """.formatted(otherUserId, employerId, suffix)))
                .andExpect(status().isCreated());
    }

    @Test
    void createReplayLimitIllegalTransitionVisibilityAndAdminForbidden() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"rent"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andReturn();
        long advanceId = objectMapper.readTree(created.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"rent"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.id").value(advanceId));

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":150.00,"reason":"rent"}
                                """))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "idem-limit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":4000.00,"reason":"too-big"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("headroom")));

        mockMvc.perform(patch("/api/admin/advances/" + advanceId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISBURSED"}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(patch("/api/admin/advances/" + advanceId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISBURSEMENT_PENDING"}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/advances/" + advanceId)
                        .header("Authorization", "Bearer " + otherEmployeeToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/employees")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/admin/advances/" + advanceId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"APPROVED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.history.length()").value(2));
    }

    private long register(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("id").asLong();
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("accessToken").asText()).isNotBlank();
        return body.path("accessToken").asText();
    }
}
