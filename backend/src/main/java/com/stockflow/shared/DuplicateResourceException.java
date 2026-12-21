package com.stockflow.shared;

public class DuplicateResourceException extends DomainException {

    public DuplicateResourceException(String detail) {
        super(ProblemType.DUPLICATE_RESOURCE, detail);
    }
}
