package com.stockflow.inventory.internal;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;

class IdempotencyKeyReusedException extends DomainException {

    IdempotencyKeyReusedException(String key) {
        super(ProblemType.IDEMPOTENCY_KEY_REUSED,
                "A chave de idempotência " + key + " já foi usada em outra operação com dados diferentes");
    }
}
