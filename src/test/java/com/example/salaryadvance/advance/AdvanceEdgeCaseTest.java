package com.example.salaryadvance.advance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.config.JwtProperties;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.security.JwtService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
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
class AdvanceEdgeCaseTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JwtProperties jwtProperties;

    private String employeeToken;
    private String adminToken;
    private long employeeUserId;
    private long inactiveUserId;
    private String inactiveToken;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        employeeUserId = register("edge-" + suffix + "@example.com");
        inactiveUserId = register("inactive-" + suffix + "@example.com");
        employeeToken = login("edge-" + suffix + "@example.com");
        inactiveToken = login("inactive-" + suffix + "@example.com");

        User admin = userRepository.save(new User(
                "admin-edge-" + suffix + "@example.com",
                passwordEncoder.encode("password123"),
                Role.ADMIN,
                Instant.now()));
        adminToken = login(admin.getEmail());

        MvcResult employerCreated = mockMvc.perform(post("/api/admin/employers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"EdgeCo-%s","payrollDay":10}
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long employerId = objectMapper.readTree(employerCreated.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/admin/employees")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":%d,"employerId":%d,"employeeCode":"E-%s","fullName":"Edge","monthlySalary":10000.00}
                                """.formatted(employeeUserId, employerId, suffix)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/admin/employees")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":%d,"employerId":%d,"employeeCode":"I-%s","fullName":"Inactive","monthlySalary":10000.00}
                                """.formatted(inactiveUserId, employerId, suffix)))
                .andExpect(status().isCreated());

        Employee inactive = employeeRepository.findByUserId(inactiveUserId).orElseThrow();
        mockMvc.perform(patch("/api/admin/employees/" + inactive.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"active":false}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    void amountBounds() throws Exception {
        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "amt-99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":99.99,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "amt-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"ok"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "amt-100001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.001,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "amt-neg")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":-1,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "amt-null")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":null,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void idempotencyKeyEdgeCases() throws Exception {
        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", "x".repeat(65))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"x"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiredAndTamperedJwtOnRealEndpoint() throws Exception {
        String expired = expiredToken(employeeUserId);
        mockMvc.perform(get("/api/employees/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        String good = jwtService.issueToken(employeeUserId, Role.EMPLOYEE);
        String tampered = good.substring(0, good.length() - 5) + "aaaaa";
        mockMvc.perform(get("/api/employees/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void inactiveEmployeeCannotRequest() throws Exception {
        mockMvc.perform(post("/api/advances")
                        .header("Authorization", "Bearer " + inactiveToken)
                        .header("Idempotency-Key", "inactive-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"reason":"nope"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void patchUnknownFieldReturns400() throws Exception {
        Employee employee = employeeRepository.findByUserId(employeeUserId).orElseThrow();
        mockMvc.perform(patch("/api/admin/employees/" + employee.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Ada","unknownField":true}
                                """))
                .andExpect(status().isBadRequest());
    }

    private long register(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("id").asLong();
    }

    private String login(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("accessToken").asText();
    }

    private String expiredToken(Long userId) {
        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("role", Role.EMPLOYEE.name())
                .issuedAt(Date.from(now.minusSeconds(120)))
                .expiration(Date.from(now.minusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
