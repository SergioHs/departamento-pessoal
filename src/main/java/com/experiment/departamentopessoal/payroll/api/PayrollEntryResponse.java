package com.experiment.departamentopessoal.payroll.api;

import com.experiment.departamentopessoal.payroll.domain.PayrollEntryType;

import java.math.BigDecimal;
import java.util.UUID;

public record PayrollEntryResponse(
        UUID id,
        UUID workerId,
        String workerName,
        PayrollEntryType type,
        String description,
        BigDecimal amount
) {
}
