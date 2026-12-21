package com.stockflow.shared;

import java.util.Map;

public class DomainException extends RuntimeException {

    private final ProblemType type;
    private final Map<String, Object> properties;

    public DomainException(ProblemType type, String detail) {
        this(type, detail, Map.of());
    }

    public DomainException(ProblemType type, String detail, Map<String, Object> properties) {
        super(detail);
        this.type = type;
        this.properties = Map.copyOf(properties);
    }

    public ProblemType type() {
        return type;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
