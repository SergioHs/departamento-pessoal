package com.experiment.departamentopessoal.termination.api;

import com.experiment.departamentopessoal.termination.domain.TerminationStatus;
import com.experiment.departamentopessoal.termination.domain.TerminationType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record TerminationResponse(
        UUID id, UUID workerId, String workerName, LocalDate terminationDate, TerminationType terminationType,
        BigDecimal referenceSalary, int workedDays, int thirteenthMonths, int vacationMonths, int vacationDays,
        int noticeDays, BigDecimal otherEarnings, BigDecimal otherDeductions,
        BigDecimal saldoSalario, BigDecimal decimoTerceiro, BigDecimal feriasProporcionais,
        BigDecimal adicionalFeriasProporcionais, BigDecimal feriasAbono, BigDecimal adicionalFeriasAbono,
        BigDecimal avisoIndenizado, BigDecimal earningsTotal, BigDecimal deductionsTotal, BigDecimal netTotal,
        TerminationStatus status, long calculationVersion, long version, Instant closedAt,
        TerminationSnapshot snapshot, boolean simulationOnly, String disclaimer
) {
}
