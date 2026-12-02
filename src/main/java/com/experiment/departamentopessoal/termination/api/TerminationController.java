package com.experiment.departamentopessoal.termination.api;

import com.experiment.departamentopessoal.termination.application.TerminationService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/terminations")
@PreAuthorize("hasAnyRole('ADMIN', 'DP')")
public class TerminationController {
    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_PAGE_OFFSET = 100_000;

    private final TerminationService service;

    public TerminationController(TerminationService service) {
        this.service = service;
    }

    @PostMapping
    public TerminationResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TerminationRequest request) {
        return service.create(companyId(jwt), request);
    }

    @GetMapping
    public TerminationPageResponse list(@AuthenticationPrincipal Jwt jwt,
                                        @RequestParam(required = false) UUID workerId,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page não pode ser negativo");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size deve estar entre 1 e 100");
        }
        if ((long) page * size > MAX_PAGE_OFFSET) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset máximo da paginação é 100000");
        }
        Sort stableSort = Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
        Page<TerminationResponse> result = service.list(companyId(jwt), workerId,
                PageRequest.of(page, size, stableSort));
        return new TerminationPageResponse(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/{id}")
    public TerminationResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(companyId(jwt), id);
    }

    @PutMapping("/{id}")
    public TerminationResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                      @Valid @RequestBody TerminationRequest request) {
        return service.update(companyId(jwt), id, request);
    }

    @PostMapping("/{id}/close")
    public TerminationResponse close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.close(companyId(jwt), id);
    }

    private UUID companyId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getClaimAsString("companyId"));
        } catch (RuntimeException exception) {
            throw new AccessDeniedException("Token sem escopo de empresa válido");
        }
    }
}
