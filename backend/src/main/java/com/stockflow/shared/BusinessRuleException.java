package com.stockflow.shared;

public class BusinessRuleException extends DomainException {

    public BusinessRuleException(String detail) {
        super(ProblemType.BUSINESS_RULE_VIOLATION, detail);
    }
}
