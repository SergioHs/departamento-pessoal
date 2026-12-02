package com.experiment.departamentopessoal.termination.api;

import java.util.List;

public record TerminationPageResponse(
        List<TerminationResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
