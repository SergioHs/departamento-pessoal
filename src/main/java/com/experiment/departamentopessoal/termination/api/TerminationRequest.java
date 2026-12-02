package com.experiment.departamentopessoal.termination.api;

import com.experiment.departamentopessoal.termination.domain.TerminationType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record TerminationRequest(
        @NotNull UUID workerId,
        @NotNull LocalDate terminationDate,
        @NotNull TerminationType terminationType,
        @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 17, fraction = 2) BigDecimal referenceSalary,
        @NotNull @Min(0) @Max(30) Integer workedDays,
        @NotNull @Min(0) @Max(12) Integer thirteenthMonths,
        @NotNull @Min(0) @Max(12) Integer vacationMonths,
        @NotNull @Min(0) @Max(30) Integer vacationDays,
        @NotNull @Min(0) @Max(90) Integer noticeDays,
        @NotNull @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal otherEarnings,
        @NotNull @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal otherDeductions
) {
}
