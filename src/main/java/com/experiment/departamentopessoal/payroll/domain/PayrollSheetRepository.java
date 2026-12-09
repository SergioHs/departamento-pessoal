package com.experiment.departamentopessoal.payroll.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PayrollSheetRepository extends JpaRepository<PayrollSheet, UUID> {

    Optional<PayrollSheet> findByCompany_IdAndYearAndMonth(UUID companyId, int year, int month);

    Optional<PayrollSheet> findByIdAndCompany_Id(UUID id, UUID companyId);

    Page<PayrollSheet> findAllByCompany_IdAndYear(UUID companyId, int year, Pageable pageable);

    Page<PayrollSheet> findAllByCompany_IdAndYearAndStatus(
            UUID companyId, int year, PayrollStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select sheet from PayrollSheet sheet where sheet.company.id = :companyId and sheet.year = :year and sheet.month = :month")
    Optional<PayrollSheet> findPeriodForUpdate(@Param("companyId") UUID companyId,
                                               @Param("year") int year,
                                               @Param("month") int month);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select sheet from PayrollSheet sheet where sheet.id = :id and sheet.company.id = :companyId")
    Optional<PayrollSheet> findForUpdate(@Param("id") UUID id, @Param("companyId") UUID companyId);
}
