package com.experiment.departamentopessoal.payroll.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PayrollSnapshot(
        String disclaimer,
        UUID payrollId,
        UUID companyId,
        int year,
        int month,
        long calculationVersion,
        Instant closedAt,
        BigDecimal earningsTotal,
        BigDecimal deductionsTotal,
        BigDecimal netTotal,
        List<PayrollEntryResponse> entries
) {
    public PayrollSnapshot {
        entries = List.copyOf(entries);
    }
}
