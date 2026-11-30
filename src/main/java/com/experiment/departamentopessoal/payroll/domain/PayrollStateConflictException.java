package com.experiment.departamentopessoal.payroll.domain;

public class PayrollStateConflictException extends RuntimeException {
    public PayrollStateConflictException(String message) {
        super(message);
    }
}
