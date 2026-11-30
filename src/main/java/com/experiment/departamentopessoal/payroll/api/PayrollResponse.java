package com.experiment.departamentopessoal.payroll.api;

import com.experiment.departamentopessoal.payroll.domain.PayrollStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PayrollResponse(
        UUID id,
        int year,
        int month,
        PayrollStatus status,
        long calculationVersion,
        BigDecimal earningsTotal,
        BigDecimal deductionsTotal,
        BigDecimal netTotal,
        List<PayrollEntryResponse> entries,
        Instant closedAt,
        PayrollSnapshot snapshot,
        boolean simulationOnly,
        String disclaimer
) {
    public PayrollResponse {
        entries = List.copyOf(entries);
    }
}
