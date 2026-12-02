package com.experiment.departamentopessoal.worker.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WorkerRepository extends JpaRepository<Worker, UUID> {
    Page<Worker> findByFullNameContainingIgnoreCase(String fullName, Pageable pageable);

    Page<Worker> findByActive(boolean active, Pageable pageable);

    Page<Worker> findByFullNameContainingIgnoreCaseAndActive(String fullName, boolean active, Pageable pageable);

    Optional<Worker> findByIdAndCompany_Id(UUID id, UUID companyId);
}
