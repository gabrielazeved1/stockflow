package com.stockflow.inventory.internal;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;
import java.math.BigDecimal;
import java.util.Map;

class InsufficientStockException extends DomainException {

    InsufficientStockException(String sku, BigDecimal available, BigDecimal requested) {
        super(ProblemType.INSUFFICIENT_STOCK,
                "Saldo insuficiente para o produto %s: disponível %s, solicitado %s"
                        .formatted(sku, available.stripTrailingZeros().toPlainString(),
                                requested.stripTrailingZeros().toPlainString()),
                Map.of("available", available, "requested", requested));
    }
}
