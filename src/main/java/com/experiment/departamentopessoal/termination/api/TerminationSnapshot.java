package com.experiment.departamentopessoal.termination.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TerminationSnapshot(
        UUID terminationId, UUID companyId, String workerName, TerminationRequest inputs,
        BigDecimal saldoSalario, BigDecimal decimoTerceiro, BigDecimal feriasProporcionais,
        BigDecimal adicionalFeriasProporcionais, BigDecimal feriasAbono, BigDecimal adicionalFeriasAbono,
        BigDecimal avisoIndenizado, BigDecimal earningsTotal, BigDecimal deductionsTotal, BigDecimal netTotal,
        long calculationVersion, Instant closedAt, boolean simulationOnly, String disclaimer
) {
}
