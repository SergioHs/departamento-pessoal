package com.experiment.departamentopessoal.payroll.application;

import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.company.domain.CompanyRepository;
import com.experiment.departamentopessoal.payroll.api.PayrollCreateRequest;
import com.experiment.departamentopessoal.payroll.api.PayrollEntryRequest;
import com.experiment.departamentopessoal.payroll.api.PayrollEntryResponse;
import com.experiment.departamentopessoal.payroll.api.PayrollResponse;
import com.experiment.departamentopessoal.payroll.api.PayrollSnapshot;
import com.experiment.departamentopessoal.payroll.api.PayrollSummaryResponse;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntry;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntryRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntryType;
import com.experiment.departamentopessoal.payroll.domain.PayrollSheet;
import com.experiment.departamentopessoal.payroll.domain.PayrollSheetRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollStateConflictException;
import com.experiment.departamentopessoal.payroll.domain.PayrollStatus;
import com.experiment.departamentopessoal.shared.application.ResourceNotFoundException;
import com.experiment.departamentopessoal.worker.domain.Worker;
import com.experiment.departamentopessoal.worker.domain.WorkerRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class PayrollService {

    private static final String DISCLAIMER =
            "SOMENTE SIMULAÇÃO — não apta a pagamento ou obrigações legais.";
    private static final BigDecimal MAX_TOTAL = new BigDecimal("99999999999999999.99");

    private final PayrollSheetRepository sheetRepository;
    private final PayrollEntryRepository entryRepository;
    private final CompanyRepository companyRepository;
    private final WorkerRepository workerRepository;
    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;

    public PayrollService(PayrollSheetRepository sheetRepository,
                          PayrollEntryRepository entryRepository,
                          CompanyRepository companyRepository,
                          WorkerRepository workerRepository,
                          EntityManager entityManager,
                          ObjectMapper objectMapper) {
        this.sheetRepository = sheetRepository;
        this.entryRepository = entryRepository;
        this.companyRepository = companyRepository;
        this.workerRepository = workerRepository;
        this.entityManager = entityManager;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PayrollResponse create(UUID companyId, PayrollCreateRequest request) {
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa do token não encontrada"));
        // Serializa a criação concorrente de folhas para a mesma empresa antes de testar a competência.
        entityManager.lock(company, LockModeType.PESSIMISTIC_WRITE);
        if (sheetRepository.findPeriodForUpdate(companyId, request.year(), request.month()).isPresent()) {
            throw new PayrollStateConflictException("Já existe uma folha para esta competência");
        }
        return toResponse(sheetRepository.save(new PayrollSheet(company, request.year(), request.month())));
    }

    @Transactional(readOnly = true)
    public PayrollResponse getByPeriod(UUID companyId, int year, int month) {
        PayrollSheet sheet = sheetRepository.findByCompany_IdAndYearAndMonth(companyId, year, month)
                .orElseThrow(() -> new ResourceNotFoundException("Folha não encontrada"));
        return toResponse(sheet);
    }

    @Transactional(readOnly = true)
    public Page<PayrollSummaryResponse> listByYear(UUID companyId, int year,
                                                   PayrollStatus status, Pageable pageable) {
        Page<PayrollSheet> sheets = status == null
                ? sheetRepository.findAllByCompany_IdAndYear(companyId, year, pageable)
                : sheetRepository.findAllByCompany_IdAndYearAndStatus(companyId, year, status, pageable);
        return sheets.map(this::toSummaryResponse);
    }

    @Transactional(readOnly = true)
    public PayrollResponse get(UUID companyId, UUID id) {
        return toResponse(findSheet(id, companyId));
    }

    @Transactional
    public PayrollResponse addEntry(UUID companyId, UUID payrollId, PayrollEntryRequest request) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        ensureOpen(sheet);
        Worker worker = findWorkerInCompany(request.workerId(), companyId);
        entryRepository.saveAndFlush(new PayrollEntry(sheet, worker, request.type(), request.description(), request.amount()));
        refreshTotals(sheet);
        return toResponse(sheetRepository.save(sheet));
    }

    @Transactional
    public PayrollResponse updateEntry(UUID companyId, UUID payrollId, UUID entryId, PayrollEntryRequest request) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        ensureOpen(sheet);
        PayrollEntry entry = findEntry(entryId, payrollId);
        Worker worker = findWorkerInCompany(request.workerId(), companyId);
        entry.update(worker, request.type(), request.description(), request.amount());
        entryRepository.saveAndFlush(entry);
        refreshTotals(sheet);
        return toResponse(sheetRepository.save(sheet));
    }

    @Transactional
    public PayrollResponse deleteEntry(UUID companyId, UUID payrollId, UUID entryId) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        ensureOpen(sheet);
        PayrollEntry entry = findEntry(entryId, payrollId);
        entryRepository.delete(entry);
        entryRepository.flush();
        refreshTotals(sheet);
        return toResponse(sheetRepository.save(sheet));
    }

    @Transactional
    public PayrollResponse preview(UUID companyId, UUID payrollId) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        sheet.moveToPreview();
        return toResponse(sheetRepository.save(sheet));
    }

    @Transactional
    public PayrollResponse check(UUID companyId, UUID payrollId) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        sheet.markChecked();
        return toResponse(sheetRepository.save(sheet));
    }

    @Transactional
    public PayrollResponse close(UUID companyId, UUID payrollId) {
        PayrollSheet sheet = lockSheet(payrollId, companyId);
        List<PayrollEntry> entries = entryRepository.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(sheet.getId());
        Instant closedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        PayrollSnapshot snapshot = new PayrollSnapshot(
                DISCLAIMER,
                sheet.getId(),
                companyId,
                sheet.getYear(),
                sheet.getMonth(),
                sheet.getCalculationVersion(),
                closedAt,
                sheet.getEarningsTotal(),
                sheet.getDeductionsTotal(),
                sheet.getNetTotal(),
                entries.stream().map(this::toEntryResponse).toList()
        );
        try {
            sheet.close(objectMapper.writeValueAsString(snapshot), closedAt);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Não foi possível registrar o snapshot da folha", exception);
        }
        return toResponse(sheetRepository.save(sheet));
    }

    private PayrollSheet findSheet(UUID id, UUID companyId) {
        return sheetRepository.findByIdAndCompany_Id(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Folha não encontrada"));
    }

    private PayrollSheet lockSheet(UUID id, UUID companyId) {
        return sheetRepository.findForUpdate(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Folha não encontrada"));
    }

    private PayrollEntry findEntry(UUID id, UUID payrollId) {
        return entryRepository.findByIdAndPayroll_Id(id, payrollId)
                .orElseThrow(() -> new ResourceNotFoundException("Lançamento não encontrado nesta folha"));
    }

    private Worker findWorkerInCompany(UUID workerId, UUID companyId) {
        return workerRepository.findByIdAndCompany_Id(workerId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Colaborador não encontrado nesta empresa"));
    }

    private void ensureOpen(PayrollSheet sheet) {
        if (sheet.getStatus() != PayrollStatus.ABERTA) {
            throw new PayrollStateConflictException("Lançamentos só podem ser alterados em folha aberta");
        }
    }

    private void refreshTotals(PayrollSheet sheet) {
        List<PayrollEntry> entries = entryRepository.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(sheet.getId());
        BigDecimal earnings = entries.stream()
                .filter(entry -> entry.getType() == PayrollEntryType.PROVENTO)
                .map(PayrollEntry::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        BigDecimal deductions = entries.stream()
                .filter(entry -> entry.getType() == PayrollEntryType.DESCONTO)
                .map(PayrollEntry::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        if (earnings.compareTo(MAX_TOTAL) > 0 || deductions.compareTo(MAX_TOTAL) > 0) {
            throw new IllegalArgumentException("Total de lançamentos excede o limite suportado");
        }
        sheet.updateTotals(earnings, deductions);
    }

    private PayrollResponse toResponse(PayrollSheet sheet) {
        List<PayrollEntry> entries = entryRepository.findAllByPayroll_IdOrderByCreatedAtAscIdAsc(sheet.getId());
        PayrollSnapshot snapshot = null;
        if (sheet.getSnapshotJson() != null) {
            try {
                snapshot = objectMapper.readValue(sheet.getSnapshotJson(), PayrollSnapshot.class);
            } catch (JacksonException exception) {
                throw new IllegalStateException("Snapshot persistido da folha está inválido", exception);
            }
        }
        return new PayrollResponse(
                sheet.getId(),
                sheet.getYear(),
                sheet.getMonth(),
                sheet.getStatus(),
                sheet.getCalculationVersion(),
                sheet.getEarningsTotal(),
                sheet.getDeductionsTotal(),
                sheet.getNetTotal(),
                entries.stream().map(this::toEntryResponse).toList(),
                sheet.getClosedAt(),
                snapshot,
                true,
                DISCLAIMER
        );
    }

    private PayrollSummaryResponse toSummaryResponse(PayrollSheet sheet) {
        return new PayrollSummaryResponse(
                sheet.getId(),
                sheet.getYear(),
                sheet.getMonth(),
                sheet.getStatus(),
                sheet.getCalculationVersion(),
                sheet.getEarningsTotal(),
                sheet.getDeductionsTotal(),
                sheet.getNetTotal(),
                sheet.getClosedAt()
        );
    }

    private PayrollEntryResponse toEntryResponse(PayrollEntry entry) {
        return new PayrollEntryResponse(
                entry.getId(),
                entry.getWorker().getId(),
                entry.getWorker().getFullName(),
                entry.getType(),
                entry.getDescription(),
                entry.getAmount()
        );
    }
}
