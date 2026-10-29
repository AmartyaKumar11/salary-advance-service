package com.example.salaryadvance.advance.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreateAdvanceRequest(
        @NotNull
                @DecimalMin(value = "100.00", inclusive = true)
                @Digits(integer = 10, fraction = 2)
                BigDecimal amount,
        @Size(max = 255) String reason) {
}
