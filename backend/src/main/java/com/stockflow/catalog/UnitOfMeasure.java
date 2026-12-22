package com.stockflow.catalog;

import java.math.BigDecimal;

public enum UnitOfMeasure {
    UN(false), CX(false), PCT(false), KG(true), L(true), M(true);

    private static final int MAX_SCALE = 3;
    private static final int MAX_INTEGER_DIGITS = 11;

    private final boolean fractional;

    UnitOfMeasure(boolean fractional) {
        this.fractional = fractional;
    }

    public boolean fractional() {
        return fractional;
    }

    public boolean accepts(BigDecimal quantity) {
        var normalized = quantity.stripTrailingZeros();
        int scale = Math.max(normalized.scale(), 0);
        int integerDigits = normalized.precision() - normalized.scale();
        return integerDigits <= MAX_INTEGER_DIGITS && scale <= (fractional ? MAX_SCALE : 0);
    }
}
