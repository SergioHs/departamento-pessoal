package com.experiment.departamentopessoal.payroll.domain;

import com.experiment.departamentopessoal.company.domain.Company;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PayrollSheetTest {
    private static final int YEAR = 2026;
    private static final int MONTH = 11;
    private static final Instant CLOSED_AT = Instant.parse("2026-11-30T12:00:00Z");
    private static final String SNAPSHOT = "{\"simulationOnly\":true}";

    private final PayrollSheet sheet = new PayrollSheet(new Company("Empresa", null, true), YEAR, MONTH);

    @Test
    void startsOpenWithZeroTotalsAndNoSnapshot() {
        assertThat(sheet.getStatus()).isEqualTo(PayrollStatus.ABERTA);
        assertThat(sheet.getEarningsTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(sheet.getDeductionsTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(sheet.getNetTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(sheet.getCalculationVersion()).isZero();
        assertThat(sheet.getSnapshotJson()).isNull();
        assertThat(sheet.getClosedAt()).isNull();
    }

    @Test
    void updatesTotalsWithExactCentsAndAllowsNegativeNet() {
        sheet.updateTotals(new BigDecimal("10.10"), new BigDecimal("12.35"));
        assertThat(sheet.getEarningsTotal()).isEqualTo(new BigDecimal("10.10"));
        assertThat(sheet.getDeductionsTotal()).isEqualTo(new BigDecimal("12.35"));
        assertThat(sheet.getNetTotal()).isEqualTo(new BigDecimal("-2.25"));
        assertThat(sheet.getCalculationVersion()).isEqualTo(1);

        sheet.updateTotals(BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(sheet.getNetTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(sheet.getCalculationVersion()).isEqualTo(2);
    }

    @Test
    void onlyAllowsOrderedTransitionsAndKeepsClosingSnapshot() {
        assertThatThrownBy(sheet::markChecked).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(() -> sheet.close(SNAPSHOT, CLOSED_AT)).isInstanceOf(PayrollStateConflictException.class);
        assertThat(sheet.getStatus()).isEqualTo(PayrollStatus.ABERTA);

        sheet.moveToPreview();
        assertThat(sheet.getStatus()).isEqualTo(PayrollStatus.PREVIA);
        assertThatThrownBy(sheet::moveToPreview).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(() -> sheet.close(SNAPSHOT, CLOSED_AT)).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(() -> sheet.updateTotals(BigDecimal.ONE, BigDecimal.ZERO))
                .isInstanceOf(PayrollStateConflictException.class);

        sheet.markChecked();
        assertThat(sheet.getStatus()).isEqualTo(PayrollStatus.CONFERIDA);
        assertThatThrownBy(sheet::markChecked).isInstanceOf(PayrollStateConflictException.class);
        sheet.close(SNAPSHOT, CLOSED_AT);

        assertThat(sheet.getStatus()).isEqualTo(PayrollStatus.FECHADA);
        assertThat(sheet.getSnapshotJson()).isEqualTo(SNAPSHOT);
        assertThat(sheet.getClosedAt()).isEqualTo(CLOSED_AT);
        assertThatThrownBy(sheet::moveToPreview).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(sheet::markChecked).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(() -> sheet.close("outro", CLOSED_AT)).isInstanceOf(PayrollStateConflictException.class);
        assertThatThrownBy(() -> sheet.updateTotals(BigDecimal.ZERO, BigDecimal.ZERO))
                .isInstanceOf(PayrollStateConflictException.class);
        assertThat(sheet.getSnapshotJson()).isEqualTo(SNAPSHOT);
    }
}
