package com.experiment.departamentopessoal.payroll.api;

import com.experiment.departamentopessoal.payroll.application.PayrollService;
import com.experiment.departamentopessoal.payroll.domain.PayrollStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@Validated
@RequestMapping("/api/v1/payrolls")
@PreAuthorize("hasAnyRole('ADMIN', 'DP')")
public class PayrollController {

    private final PayrollService payrollService;

    public PayrollController(PayrollService payrollService) {
        this.payrollService = payrollService;
    }

    @PostMapping
    public PayrollResponse create(@AuthenticationPrincipal Jwt jwt,
                                  @Valid @RequestBody PayrollCreateRequest request) {
        return payrollService.create(companyId(jwt), request);
    }

    @GetMapping
    public Object getByPeriodOrHistory(@AuthenticationPrincipal Jwt jwt,
                                       @RequestParam(required = false) @Min(1) @Max(9999) Integer year,
                                       @RequestParam(required = false) @Min(1) @Max(12) Integer month,
                                       @RequestParam(required = false) PayrollStatus status,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        if (year == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    month == null ? "year é obrigatório para o histórico" : "year é obrigatório");
        }
        if (month != null) {
            if (status != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "status só pode ser informado no histórico por ano");
            }
            return payrollService.getByPeriod(companyId(jwt), year, month);
        }
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page não pode ser negativo");
        }
        if (size < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size deve ser maior que zero");
        }
        Sort sort = Sort.by(Sort.Order.desc("month"));
        Page<PayrollSummaryResponse> result = payrollService.listByYear(
                companyId(jwt), year, status, PageRequest.of(page, Math.min(size, 100), sort));
        return new PayrollPageResponse(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/{id}")
    public PayrollResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return payrollService.get(companyId(jwt), id);
    }

    @PostMapping("/{id}/entries")
    public PayrollResponse addEntry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                    @Valid @RequestBody PayrollEntryRequest request) {
        return payrollService.addEntry(companyId(jwt), id, request);
    }

    @PutMapping("/{id}/entries/{entryId}")
    public PayrollResponse updateEntry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                       @PathVariable UUID entryId, @Valid @RequestBody PayrollEntryRequest request) {
        return payrollService.updateEntry(companyId(jwt), id, entryId, request);
    }

    @DeleteMapping("/{id}/entries/{entryId}")
    public PayrollResponse deleteEntry(@AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID id, @PathVariable UUID entryId) {
        return payrollService.deleteEntry(companyId(jwt), id, entryId);
    }

    @PostMapping("/{id}/preview")
    public PayrollResponse preview(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return payrollService.preview(companyId(jwt), id);
    }

    @PostMapping("/{id}/check")
    public PayrollResponse check(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return payrollService.check(companyId(jwt), id);
    }

    @PostMapping("/{id}/close")
    public PayrollResponse close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return payrollService.close(companyId(jwt), id);
    }

    private UUID companyId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getClaimAsString("companyId"));
        } catch (RuntimeException exception) {
            throw new AccessDeniedException("Token sem escopo de empresa válido");
        }
    }
}
