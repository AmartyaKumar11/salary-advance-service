package com.example.salaryadvance.advance.dto;

import com.example.salaryadvance.advance.AdvanceStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateAdvanceStatusRequest(@NotNull AdvanceStatus status) {
}
