package com.experiment.departamentopessoal.payroll.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayrollEntryRepository extends JpaRepository<PayrollEntry, UUID> {
    List<PayrollEntry> findAllByPayroll_IdOrderByCreatedAtAscIdAsc(UUID payrollId);

    Optional<PayrollEntry> findByIdAndPayroll_Id(UUID id, UUID payrollId);
}
