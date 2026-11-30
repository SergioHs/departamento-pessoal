package com.experiment.departamentopessoal.payroll.domain;

import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.shared.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_sheet", uniqueConstraints = {
        @UniqueConstraint(name = "uk_payroll_sheet_company_period",
                columnNames = {"company_id", "period_year", "period_month"}),
        @UniqueConstraint(name = "uk_payroll_sheet_id_company", columnNames = {"id", "company_id"})
})
public class PayrollSheet extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, foreignKey = @ForeignKey(name = "fk_payroll_sheet_company"))
    private Company company;

    @Column(name = "period_year", nullable = false)
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int year;

    @Column(name = "period_month", nullable = false)
    @JdbcTypeCode(SqlTypes.TINYINT)
    private int month;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollStatus status = PayrollStatus.ABERTA;

    @Column(name = "earnings_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal earningsTotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "deductions_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal deductionsTotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "net_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal netTotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "calculation_version", nullable = false)
    private long calculationVersion;

    @Lob
    @Column(name = "snapshot_json")
    private String snapshotJson;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected PayrollSheet() {
    }

    public PayrollSheet(Company company, int year, int month) {
        this.company = company;
        this.year = year;
        this.month = month;
    }

    public void updateTotals(BigDecimal earnings, BigDecimal deductions) {
        ensureOpen();
        earningsTotal = earnings.setScale(2);
        deductionsTotal = deductions.setScale(2);
        netTotal = earningsTotal.subtract(deductionsTotal).setScale(2);
        calculationVersion++;
    }

    public void moveToPreview() {
        ensureStatus(PayrollStatus.ABERTA);
        status = PayrollStatus.PREVIA;
    }

    public void markChecked() {
        ensureStatus(PayrollStatus.PREVIA);
        status = PayrollStatus.CONFERIDA;
    }

    public void close(String snapshotJson, Instant closedAt) {
        ensureStatus(PayrollStatus.CONFERIDA);
        this.snapshotJson = snapshotJson;
        this.closedAt = closedAt;
        status = PayrollStatus.FECHADA;
    }

    private void ensureOpen() {
        ensureStatus(PayrollStatus.ABERTA);
    }

    private void ensureStatus(PayrollStatus expected) {
        if (status != expected) {
            throw new PayrollStateConflictException("Operação incompatível com o status atual da folha");
        }
    }

    public Company getCompany() {
        return company;
    }

    public int getYear() {
        return year;
    }

    public int getMonth() {
        return month;
    }

    public PayrollStatus getStatus() {
        return status;
    }

    public BigDecimal getEarningsTotal() {
        return earningsTotal;
    }

    public BigDecimal getDeductionsTotal() {
        return deductionsTotal;
    }

    public BigDecimal getNetTotal() {
        return netTotal;
    }

    public long getCalculationVersion() {
        return calculationVersion;
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
