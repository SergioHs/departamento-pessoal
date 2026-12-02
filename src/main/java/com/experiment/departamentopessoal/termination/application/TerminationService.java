package com.experiment.departamentopessoal.termination.application;

import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.company.domain.CompanyRepository;
import com.experiment.departamentopessoal.shared.application.ResourceNotFoundException;
import com.experiment.departamentopessoal.termination.api.TerminationRequest;
import com.experiment.departamentopessoal.termination.api.TerminationResponse;
import com.experiment.departamentopessoal.termination.api.TerminationSnapshot;
import com.experiment.departamentopessoal.termination.domain.Termination;
import com.experiment.departamentopessoal.termination.domain.TerminationAmounts;
import com.experiment.departamentopessoal.termination.domain.TerminationConflictException;
import com.experiment.departamentopessoal.termination.domain.TerminationRepository;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class TerminationService {
    private static final String DISCLAIMER = "SOMENTE SIMULAÇÃO — não apta a pagamento ou obrigações legais, fiscais ou trabalhistas.";
    private final TerminationRepository repository;
    private final CompanyRepository companies;
    private final WorkerRepository workers;
    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;

    public TerminationService(TerminationRepository repository, CompanyRepository companies, WorkerRepository workers,
                              EntityManager entityManager, ObjectMapper objectMapper) {
        this.repository = repository;
        this.companies = companies;
        this.workers = workers;
        this.entityManager = entityManager;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TerminationResponse create(UUID companyId, TerminationRequest request) {
        Company company = lockCompany(companyId);
        Worker worker = lockWorker(companyId, request);
        ensureNoOtherOpen(companyId, worker.getId(), null);
        Termination termination = new Termination(company, worker, request, TerminationAmounts.calculate(request));
        return response(repository.saveAndFlush(termination));
    }

    @Transactional(readOnly = true)
    public Page<TerminationResponse> list(UUID companyId, UUID workerId, Pageable pageable) {
        if (workerId != null) {
            findWorker(companyId, workerId);
            return repository.findAllByCompany_IdAndWorker_Id(companyId, workerId, pageable)
                    .map(this::response);
        }
        return repository.findAllByCompany_Id(companyId, pageable).map(this::response);
    }

    @Transactional(readOnly = true)
    public TerminationResponse get(UUID companyId, UUID id) {
        return response(repository.findByIdAndCompany_Id(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Rescisão não encontrada")));
    }

    @Transactional
    public TerminationResponse update(UUID companyId, UUID id, TerminationRequest request) {
        lockCompany(companyId);
        Termination termination = lockTermination(companyId, id);
        termination.ensureOpen();
        Worker worker = lockWorker(companyId, request);
        ensureNoOtherOpen(companyId, worker.getId(), id);
        termination.update(worker, request, TerminationAmounts.calculate(request));
        return response(repository.saveAndFlush(termination));
    }

    @Transactional
    public TerminationResponse close(UUID companyId, UUID id) {
        lockCompany(companyId);
        Termination termination = lockTermination(companyId, id);
        termination.ensureOpen();
        Instant closedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        TerminationAmounts a = termination.amounts();
        TerminationSnapshot snapshot = new TerminationSnapshot(id, companyId, termination.getWorker().getFullName(),
                termination.inputs(), a.saldoSalario(), a.decimoTerceiro(), a.feriasProporcionais(),
                a.adicionalFeriasProporcionais(), a.feriasAbono(), a.adicionalFeriasAbono(),
                a.avisoIndenizado(), a.earningsTotal(), a.deductionsTotal(), a.netTotal(),
                termination.getCalculationVersion(), closedAt, true, DISCLAIMER);
        try {
            termination.close(objectMapper.writeValueAsString(snapshot), closedAt);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Não foi possível registrar o snapshot da rescisão", exception);
        }
        return response(repository.saveAndFlush(termination));
    }

    private Company lockCompany(UUID companyId) {
        Company company = companies.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa do token não encontrada"));
        entityManager.lock(company, LockModeType.PESSIMISTIC_WRITE);
        return company;
    }

    private Termination lockTermination(UUID companyId, UUID id) {
        return repository.findForUpdate(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Rescisão não encontrada"));
    }

    private Worker findWorker(UUID companyId, UUID workerId) {
        return workers.findByIdAndCompany_Id(workerId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Colaborador não encontrado nesta empresa"));
    }

    private Worker lockWorker(UUID companyId, TerminationRequest request) {
        Worker worker = findWorker(companyId, request.workerId());
        entityManager.refresh(worker, LockModeType.PESSIMISTIC_WRITE);
        if (!worker.getCompany().getId().equals(companyId)) {
            throw new ResourceNotFoundException("Colaborador não encontrado nesta empresa");
        }
        if (request.terminationDate().isBefore(worker.getAdmissionDate())) {
            throw new IllegalArgumentException("Data de rescisão anterior à admissão");
        }
        return worker;
    }

    private void ensureNoOtherOpen(UUID companyId, UUID workerId, UUID currentId) {
        repository.findOpenForUpdate(companyId, workerId).ifPresent(existing -> {
            if (!existing.getId().equals(currentId)) {
                throw new TerminationConflictException("Já existe uma rescisão aberta para este colaborador");
            }
        });
    }

    private TerminationResponse response(Termination t) {
        TerminationSnapshot snapshot = null;
        if (t.getSnapshotJson() != null) {
            try {
                snapshot = objectMapper.readValue(t.getSnapshotJson(), TerminationSnapshot.class);
            } catch (JacksonException exception) {
                throw new IllegalStateException("Snapshot persistido da rescisão está inválido", exception);
            }
        }
        TerminationRequest r = t.inputs();
        TerminationAmounts a = t.amounts();
        return new TerminationResponse(t.getId(), r.workerId(),
                snapshot == null ? t.getWorker().getFullName() : snapshot.workerName(),
                r.terminationDate(), r.terminationType(), r.referenceSalary(), r.workedDays(),
                r.thirteenthMonths(), r.vacationMonths(), r.vacationDays(), r.noticeDays(),
                r.otherEarnings(), r.otherDeductions(), a.saldoSalario(), a.decimoTerceiro(),
                a.feriasProporcionais(), a.adicionalFeriasProporcionais(), a.feriasAbono(),
                a.adicionalFeriasAbono(), a.avisoIndenizado(), a.earningsTotal(), a.deductionsTotal(),
                a.netTotal(), t.getStatus(), t.getCalculationVersion(), t.getVersion(), t.getClosedAt(),
                snapshot, true, DISCLAIMER);
    }
}
