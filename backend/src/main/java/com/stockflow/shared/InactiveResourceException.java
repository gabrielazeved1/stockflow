package com.stockflow.shared;

public class InactiveResourceException extends DomainException {

    public InactiveResourceException(String detail) {
        super(ProblemType.INACTIVE_RESOURCE, detail);
    }
}
