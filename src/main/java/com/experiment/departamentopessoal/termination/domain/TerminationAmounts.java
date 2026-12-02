package com.experiment.departamentopessoal.termination.domain;

import com.experiment.departamentopessoal.termination.api.TerminationRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;

public record TerminationAmounts(
        BigDecimal saldoSalario, BigDecimal decimoTerceiro, BigDecimal feriasProporcionais,
        BigDecimal adicionalFeriasProporcionais, BigDecimal feriasAbono, BigDecimal adicionalFeriasAbono,
        BigDecimal avisoIndenizado, BigDecimal earningsTotal, BigDecimal deductionsTotal, BigDecimal netTotal
) {
    private static final BigDecimal MAX = new BigDecimal("99999999999999999.99");

    public static TerminationAmounts calculate(TerminationRequest request) {
        BigDecimal salary = request.referenceSalary();
        BigDecimal saldo = proportion(salary, request.workedDays(), 30);
        BigDecimal thirteenth = proportion(salary, request.thirteenthMonths(), 12);
        BigDecimal vacation = proportion(salary, request.vacationMonths(), 12);
        BigDecimal vacationExtra = proportion(vacation, 1, 3);
        BigDecimal abono = proportion(salary, request.vacationDays(), 30);
        BigDecimal abonoExtra = proportion(abono, 1, 3);
        BigDecimal notice = proportion(salary, request.noticeDays(), 30);
        BigDecimal earnings = saldo.add(thirteenth).add(vacation).add(vacationExtra)
                .add(abono).add(abonoExtra).add(notice).add(request.otherEarnings()).setScale(2);
        BigDecimal deductions = request.otherDeductions().setScale(2);
        BigDecimal net = earnings.subtract(deductions);
        if (earnings.compareTo(MAX) > 0 || deductions.compareTo(MAX) > 0 || net.abs().compareTo(MAX) > 0) {
            throw new IllegalArgumentException("Totais excedem o limite decimal(19,2)");
        }
        return new TerminationAmounts(saldo, thirteenth, vacation, vacationExtra, abono, abonoExtra,
                notice, earnings, deductions, net);
    }

    private static BigDecimal proportion(BigDecimal value, int multiplier, int divisor) {
        return value.multiply(BigDecimal.valueOf(multiplier))
                .divide(BigDecimal.valueOf(divisor), 2, RoundingMode.HALF_UP);
    }
}
