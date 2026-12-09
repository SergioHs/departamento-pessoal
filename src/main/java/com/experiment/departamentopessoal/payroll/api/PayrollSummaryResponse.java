package com.experiment.departamentopessoal.payroll.api;

import com.experiment.departamentopessoal.payroll.domain.PayrollStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PayrollSummaryResponse(
        UUID id,
        int year,
        int month,
        PayrollStatus status,
        long calculationVersion,
        BigDecimal earningsTotal,
        BigDecimal deductionsTotal,
        BigDecimal netTotal,
        Instant closedAt
) {
}
