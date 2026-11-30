package com.experiment.departamentopessoal.payroll.domain;

import com.experiment.departamentopessoal.shared.domain.BaseEntity;
import com.experiment.departamentopessoal.worker.domain.Worker;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "payroll_entry", indexes = {
        @Index(name = "idx_payroll_entry_sheet", columnList = "payroll_id, company_id"),
        @Index(name = "idx_payroll_entry_worker", columnList = "worker_id, company_id")
})
public class PayrollEntry extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payroll_id", nullable = false, foreignKey = @ForeignKey(name = "fk_payroll_entry_sheet"))
    private PayrollSheet payroll;

    @Column(name = "company_id", nullable = false, length = 36, updatable = false)
    @JdbcTypeCode(SqlTypes.CHAR)
    private UUID companyId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false, foreignKey = @ForeignKey(name = "fk_payroll_entry_worker"))
    private Worker worker;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20)
    private PayrollEntryType type;

    @Column(name = "description", nullable = false, length = 160)
    private String description;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    protected PayrollEntry() {
    }

    public PayrollEntry(PayrollSheet payroll, Worker worker, PayrollEntryType type, String description, BigDecimal amount) {
        this.payroll = payroll;
        this.companyId = payroll.getCompany().getId();
        this.worker = worker;
        this.type = type;
        this.description = description;
        this.amount = amount.setScale(2);
    }

    public void update(Worker worker, PayrollEntryType type, String description, BigDecimal amount) {
        this.worker = worker;
        this.type = type;
        this.description = description;
        this.amount = amount.setScale(2);
    }

    public PayrollSheet getPayroll() {
        return payroll;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public Worker getWorker() {
        return worker;
    }

    public PayrollEntryType getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
