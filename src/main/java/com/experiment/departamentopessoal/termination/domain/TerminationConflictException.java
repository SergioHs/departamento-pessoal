package com.experiment.departamentopessoal.termination.domain;

public class TerminationConflictException extends RuntimeException {
    public TerminationConflictException(String message) {
        super(message);
    }
}
