package com.experiment.departamentopessoal.payroll.api;

import com.experiment.departamentopessoal.payroll.domain.PayrollEntryType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record PayrollEntryRequest(
        @NotNull UUID workerId,
        @NotNull PayrollEntryType type,
        @NotBlank @Size(max = 160) String description,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount
) {
}
