package com.example.salaryadvance.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.salaryadvance.advance.AdvanceLimitExceededException;
import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceService;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.partner.DisbursementService;
import com.example.salaryadvance.support.MySqlFixtures;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class BusinessMetricsIntegrationTest {

    @Autowired
    private MeterRegistry registry;
    @Autowired
    private AdvanceService advanceService;
    @Autowired
    private DisbursementService disbursementService;
    @Autowired
    private MySqlFixtures fixtures;

    @Test
    void createReplayAndLimitRejectionAreCountedSeparately() {
        Employee employee = fixtures.employee(fixtures.employer(), "1000.00"); // limit 400.00
        Long userId = employee.getUser().getId();
        double created = count("salaryadvance.advances.creations");
        double replays = count("salaryadvance.advances.replays");
        double rejections = count("salaryadvance.advances.limit.rejections");

        CreateAdvanceRequest body = new CreateAdvanceRequest(new BigDecimal("300.00"), "rent");
        advanceService.create(userId, "metrics-k1", body);
        advanceService.create(userId, "metrics-k1", body);
        assertThatThrownBy(() -> advanceService.create(
                        userId, "metrics-k2", new CreateAdvanceRequest(new BigDecimal("200.00"), "more")))
                .isInstanceOf(AdvanceLimitExceededException.class);

        assertThat(count("salaryadvance.advances.creations") - created).isEqualTo(1.0);
        assertThat(count("salaryadvance.advances.replays") - replays).isEqualTo(1.0);
        assertThat(count("salaryadvance.advances.limit.rejections") - rejections).isEqualTo(1.0);
    }

    @Test
    void disbursementOutcomeIsCountedByStageAndOutcome() {
        AdvanceRequest approved = fixtures.advance(
                fixtures.employee(fixtures.employer(), "10000.00"), "500.00", AdvanceStatus.APPROVED);
        Long adminId = fixtures.user(Role.ADMIN).getId();
        double before = disbursements("disburse", "success");

        disbursementService.start(approved.getId(), adminId); // test profile: failure and timeout rates are 0

        assertThat(disbursements("disburse", "success") - before).isEqualTo(1.0);
    }

    private double count(String name) {
        return registry.get(name).counter().count();
    }

    private double disbursements(String stage, String outcome) {
        return registry.get("salaryadvance.disbursement.outcomes")
                .tags("stage", stage, "outcome", outcome)
                .counter()
                .count();
    }
}
