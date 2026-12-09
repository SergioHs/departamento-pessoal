package com.experiment.departamentopessoal.payroll.api;

import java.util.List;

public record PayrollPageResponse(
        List<PayrollSummaryResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
