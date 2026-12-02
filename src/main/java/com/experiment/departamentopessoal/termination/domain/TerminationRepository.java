package com.experiment.departamentopessoal.termination.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface TerminationRepository extends JpaRepository<Termination, UUID> {
    Optional<Termination> findByIdAndCompany_Id(UUID id, UUID companyId);
    Page<Termination> findAllByCompany_Id(UUID companyId, Pageable pageable);
    Page<Termination> findAllByCompany_IdAndWorker_Id(UUID companyId, UUID workerId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Termination t where t.id = :id and t.company.id = :companyId")
    Optional<Termination> findForUpdate(@Param("id") UUID id, @Param("companyId") UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Termination t where t.company.id = :companyId and t.openWorkerId = :workerId")
    Optional<Termination> findOpenForUpdate(@Param("companyId") UUID companyId, @Param("workerId") UUID workerId);
}
