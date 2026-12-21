package com.stockflow.shared;

public class ResourceNotFoundException extends DomainException {

    public ResourceNotFoundException(String detail) {
        super(ProblemType.NOT_FOUND, detail);
    }
}
