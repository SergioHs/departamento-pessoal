package com.experiment.departamentopessoal.termination.domain;

import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.shared.domain.BaseEntity;
import com.experiment.departamentopessoal.termination.api.TerminationRequest;
import com.experiment.departamentopessoal.worker.domain.Worker;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "simulated_termination")
public class Termination extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "open_worker_id", length = 36)
    private UUID openWorkerId;

    @Column(name = "termination_date", nullable = false)
    private LocalDate terminationDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "termination_type", nullable = false, length = 40)
    private TerminationType terminationType;
    @Column(name = "reference_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal referenceSalary;
    @Column(name = "worked_days", nullable = false)
    private int workedDays;
    @Column(name = "thirteenth_months", nullable = false)
    private int thirteenthMonths;
    @Column(name = "vacation_months", nullable = false)
    private int vacationMonths;
    @Column(name = "vacation_days", nullable = false)
    private int vacationDays;
    @Column(name = "notice_days", nullable = false)
    private int noticeDays;
    @Column(name = "other_earnings", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherEarnings;
    @Column(name = "other_deductions", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherDeductions;
    @Column(name = "saldo_salario", nullable = false, precision = 19, scale = 2)
    private BigDecimal saldoSalario;
    @Column(name = "decimo_terceiro", nullable = false, precision = 19, scale = 2)
    private BigDecimal decimoTerceiro;
    @Column(name = "ferias_proporcionais", nullable = false, precision = 19, scale = 2)
    private BigDecimal feriasProporcionais;
    @Column(name = "adicional_ferias_proporcionais", nullable = false, precision = 19, scale = 2)
    private BigDecimal adicionalFeriasProporcionais;
    @Column(name = "ferias_abono", nullable = false, precision = 19, scale = 2)
    private BigDecimal feriasAbono;
    @Column(name = "adicional_ferias_abono", nullable = false, precision = 19, scale = 2)
    private BigDecimal adicionalFeriasAbono;
    @Column(name = "aviso_indenizado", nullable = false, precision = 19, scale = 2)
    private BigDecimal avisoIndenizado;
    @Column(name = "earnings_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal earningsTotal;
    @Column(name = "deductions_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal deductionsTotal;
    @Column(name = "net_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal netTotal;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TerminationStatus status = TerminationStatus.ABERTA;
    @Column(name = "calculation_version", nullable = false)
    private long calculationVersion;
    @Lob
    @Column(name = "snapshot_json")
    private String snapshotJson;
    @Column(name = "closed_at")
    private Instant closedAt;

    protected Termination() {}

    public Termination(Company company, Worker worker, TerminationRequest request, TerminationAmounts amounts) {
        this.company = company;
        update(worker, request, amounts);
    }

    public void ensureOpen() {
        if (status != TerminationStatus.ABERTA) {
            throw new TerminationConflictException("Rescisão fechada é imutável");
        }
    }

    public void update(Worker worker, TerminationRequest request, TerminationAmounts amounts) {
        ensureOpen();
        this.worker = worker;
        openWorkerId = worker.getId();
        terminationDate = request.terminationDate();
        terminationType = request.terminationType();
        referenceSalary = request.referenceSalary().setScale(2);
        workedDays = request.workedDays();
        thirteenthMonths = request.thirteenthMonths();
        vacationMonths = request.vacationMonths();
        vacationDays = request.vacationDays();
        noticeDays = request.noticeDays();
        otherEarnings = request.otherEarnings().setScale(2);
        otherDeductions = request.otherDeductions().setScale(2);
        saldoSalario = amounts.saldoSalario();
        decimoTerceiro = amounts.decimoTerceiro();
        feriasProporcionais = amounts.feriasProporcionais();
        adicionalFeriasProporcionais = amounts.adicionalFeriasProporcionais();
        feriasAbono = amounts.feriasAbono();
        adicionalFeriasAbono = amounts.adicionalFeriasAbono();
        avisoIndenizado = amounts.avisoIndenizado();
        earningsTotal = amounts.earningsTotal();
        deductionsTotal = amounts.deductionsTotal();
        netTotal = amounts.netTotal();
        calculationVersion++;
    }

    public void close(String json, Instant instant) {
        ensureOpen();
        snapshotJson = json;
        closedAt = instant;
        openWorkerId = null;
        status = TerminationStatus.FECHADA;
    }

    public Worker getWorker() { return worker; }
    public TerminationStatus getStatus() { return status; }
    public long getCalculationVersion() { return calculationVersion; }
    public Instant getClosedAt() { return closedAt; }
    public String getSnapshotJson() { return snapshotJson; }
    public TerminationRequest inputs() {
        return new TerminationRequest(worker.getId(), terminationDate, terminationType, referenceSalary,
                workedDays, thirteenthMonths, vacationMonths, vacationDays, noticeDays, otherEarnings, otherDeductions);
    }
    public TerminationAmounts amounts() {
        return new TerminationAmounts(saldoSalario, decimoTerceiro, feriasProporcionais,
                adicionalFeriasProporcionais, feriasAbono, adicionalFeriasAbono, avisoIndenizado,
                earningsTotal, deductionsTotal, netTotal);
    }
}
