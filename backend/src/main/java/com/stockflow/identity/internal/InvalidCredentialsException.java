package com.stockflow.identity.internal;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;

// mensagem única de propósito, não pode revelar se o e-mail existe ou se a conta está inativa
class InvalidCredentialsException extends DomainException {

    InvalidCredentialsException() {
        super(ProblemType.UNAUTHORIZED, "Credenciais inválidas.");
    }
}
