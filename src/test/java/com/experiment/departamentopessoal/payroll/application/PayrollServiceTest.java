package com.experiment.departamentopessoal.payroll.application;

import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.company.domain.CompanyRepository;
import com.experiment.departamentopessoal.payroll.api.PayrollCreateRequest;
import com.experiment.departamentopessoal.payroll.api.PayrollEntryRequest;
import com.experiment.departamentopessoal.payroll.api.PayrollResponse;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntry;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntryRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntryType;
import com.experiment.departamentopessoal.payroll.domain.PayrollSheet;
import com.experiment.departamentopessoal.payroll.domain.PayrollSheetRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollStateConflictException;
import com.experiment.departamentopessoal.shared.application.ResourceNotFoundException;
import com.experiment.departamentopessoal.worker.domain.Worker;
import com.experiment.departamentopessoal.worker.domain.WorkerRepository;
import tools.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PayrollServiceTest {
    private static final int YEAR = 2026;
    private static final int MONTH = 11;
    private static final BigDecimal MAX_TOTAL = new BigDecimal("99999999999999999.99");
    private final UUID companyId = UUID.randomUUID();
    private final UUID payrollId = UUID.randomUUID();
    private final UUID workerId = UUID.randomUUID();
    private final PayrollSheetRepository sheets = mock(PayrollSheetRepository.class);
    private final PayrollEntryRepository entries = mock(PayrollEntryRepository.class);
    private final CompanyRepository companies = mock(CompanyRepository.class);
    private final WorkerRepository workers = mock(WorkerRepository.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final ObjectMapper objectMapper = mock(ObjectMapper.class);
    private final Company company = mock(Company.class);
    private final Worker worker = mock(Worker.class);
    private PayrollSheet sheet;
    private PayrollService service;

    @BeforeEach
    void setUp() {
        when(company.getId()).thenReturn(companyId);
        when(worker.getId()).thenReturn(workerId);
        when(worker.getFullName()).thenReturn("Colaborador");
        sheet = spy(new PayrollSheet(company, YEAR, MONTH));
        doReturn(payrollId).when(sheet).getId();
        service = new PayrollService(sheets, entries, companies, workers, entityManager, objectMapper);
    }

    @Test
    void locksCompanyBeforeCheckingDuplicatePeriod() {
        when(companies.findById(companyId)).thenReturn(Optional.of(company));
        when(sheets.findPeriodForUpdate(companyId, YEAR, MONTH)).thenReturn(Optional.of(sheet));

        assertThatThrownBy(() -> service.create(companyId, new PayrollCreateRequest(YEAR, MONTH)))
                .isInstanceOf(PayrollStateConflictException.class);
        var order = inOrder(entityManager, sheets);
        order.verify(entityManager).lock(company, LockModeType.PESSIMISTIC_WRITE);
        order.verify(sheets).findPeriodForUpdate(companyId, YEAR, MONTH);
        verify(sheets, never()).save(any());
    }

    @Test
    void recomputesSeparateTotalsAfterAddingEntry() {
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.of(sheet));
        when(workers.findByIdAndCompany_Id(workerId, companyId)).thenReturn(Optional.of(worker));
        PayrollEntry earning = new PayrollEntry(sheet, worker, PayrollEntryType.PROVENTO, "Provento", new BigDecimal("100.10"));
        PayrollEntry deduction = new PayrollEntry(sheet, worker, PayrollEntryType.DESCONTO, "Desconto", new BigDecimal("120.25"));
        when(entries.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(payrollId)).thenReturn(List.of(earning, deduction));
        when(sheets.save(sheet)).thenReturn(sheet);

        PayrollResponse response = service.addEntry(companyId, payrollId,
                new PayrollEntryRequest(workerId, PayrollEntryType.PROVENTO, "Provento", new BigDecimal("100.10")));

        assertThat(response.earningsTotal()).isEqualTo(new BigDecimal("100.10"));
        assertThat(response.deductionsTotal()).isEqualTo(new BigDecimal("120.25"));
        assertThat(response.netTotal()).isEqualTo(new BigDecimal("-20.15"));
        assertThat(response.calculationVersion()).isEqualTo(1);
        assertThat(response.entries()).hasSize(2);
        assertThat(response.simulationOnly()).isTrue();
        verify(entries).saveAndFlush(any(PayrollEntry.class));
    }

    @Test
    void rejectsWorkerOutsideCompanyWithoutSaving() {
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.of(sheet));
        when(workers.findByIdAndCompany_Id(workerId, companyId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.addEntry(companyId, payrollId,
                new PayrollEntryRequest(workerId, PayrollEntryType.PROVENTO, "Ajuste", BigDecimal.ONE)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(entries, never()).saveAndFlush(any());
        assertThat(sheet.getCalculationVersion()).isZero();
    }

    @Test
    void acceptsMaximumDecimal19Scale2TotalsIndependently() {
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.of(sheet));
        when(workers.findByIdAndCompany_Id(workerId, companyId)).thenReturn(Optional.of(worker));
        PayrollEntry earning = new PayrollEntry(sheet, worker, PayrollEntryType.PROVENTO, "Provento", MAX_TOTAL);
        PayrollEntry deduction = new PayrollEntry(sheet, worker, PayrollEntryType.DESCONTO, "Desconto", MAX_TOTAL);
        when(entries.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(payrollId))
                .thenReturn(List.of(earning, deduction));
        when(sheets.save(sheet)).thenReturn(sheet);

        PayrollResponse response = service.addEntry(companyId, payrollId,
                new PayrollEntryRequest(workerId, PayrollEntryType.PROVENTO, "Provento", MAX_TOTAL));

        assertThat(response.earningsTotal()).isEqualByComparingTo(MAX_TOTAL);
        assertThat(response.deductionsTotal()).isEqualByComparingTo(MAX_TOTAL);
        assertThat(response.netTotal()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.calculationVersion()).isEqualTo(1);
    }

    @Test
    void rejectsTotalAboveDecimal19Scale2BeforeUpdatingSheetTotals() {
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.of(sheet));
        when(workers.findByIdAndCompany_Id(workerId, companyId)).thenReturn(Optional.of(worker));
        PayrollEntry existing = new PayrollEntry(sheet, worker, PayrollEntryType.PROVENTO, "Existente", MAX_TOTAL);
        PayrollEntry overflowing = new PayrollEntry(sheet, worker, PayrollEntryType.PROVENTO, "Excedente",
                new BigDecimal("0.01"));
        when(entries.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(payrollId))
                .thenReturn(List.of(existing, overflowing));

        assertThatThrownBy(() -> service.addEntry(companyId, payrollId,
                new PayrollEntryRequest(workerId, PayrollEntryType.PROVENTO, "Excedente",
                        new BigDecimal("0.01"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Total de lançamentos excede o limite suportado");

        assertThat(sheet.getEarningsTotal()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(sheet.getCalculationVersion()).isZero();
        verify(sheets, never()).save(sheet);
    }

    @Test
    void rejectsMutationBeforeLookingUpWorkerWhenSheetIsNotOpen() {
        sheet.moveToPreview();
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.of(sheet));

        assertThatThrownBy(() -> service.addEntry(companyId, payrollId,
                new PayrollEntryRequest(workerId, PayrollEntryType.PROVENTO, "Ajuste", BigDecimal.ONE)))
                .isInstanceOf(PayrollStateConflictException.class);
        verifyNoInteractions(workers, entries);
    }

    @Test
    void rejectsMutationWhenScopedSheetDoesNotExist() {
        when(sheets.findForUpdate(payrollId, companyId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteEntry(companyId, payrollId, UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(entries);
    }
}
