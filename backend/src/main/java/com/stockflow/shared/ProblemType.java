package com.stockflow.shared;

import java.net.URI;
import org.springframework.http.HttpStatus;

public enum ProblemType {

    VALIDATION_ERROR("validation-error", "Dados inválidos", "Um ou mais campos são inválidos.", HttpStatus.BAD_REQUEST),
    MISSING_IDEMPOTENCY_KEY("missing-idempotency-key", "Chave de idempotência ausente",
            "Envie o header Idempotency-Key.", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED("unauthorized", "Não autenticado", "Credenciais ausentes ou inválidas.", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("forbidden", "Acesso negado", "Seu perfil não permite esta operação.", HttpStatus.FORBIDDEN),
    NOT_FOUND("not-found", "Recurso não encontrado", "O recurso solicitado não existe.", HttpStatus.NOT_FOUND),
    DUPLICATE_RESOURCE("duplicate-resource", "Recurso duplicado", "O recurso já está cadastrado.", HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_REUSED("idempotency-key-reused", "Chave de idempotência reutilizada",
            "A chave já foi usada com dados diferentes.", HttpStatus.CONFLICT),
    CONCURRENT_MODIFICATION("concurrent-modification", "Alteração concorrente",
            "O recurso foi alterado por outra pessoa. Recarregue e tente novamente.", HttpStatus.CONFLICT),
    INSUFFICIENT_STOCK("insufficient-stock", "Saldo insuficiente", "O saldo disponível não atende a operação.",
            HttpStatus.UNPROCESSABLE_CONTENT),
    INACTIVE_RESOURCE("inactive-resource", "Recurso inativo", "O recurso está inativo.", HttpStatus.UNPROCESSABLE_CONTENT),
    BUSINESS_RULE_VIOLATION("business-rule-violation", "Regra de negócio violada",
            "A operação viola uma regra de negócio.", HttpStatus.UNPROCESSABLE_CONTENT),
    INTERNAL_ERROR("internal-error", "Erro interno", "Ocorreu um erro inesperado.", HttpStatus.INTERNAL_SERVER_ERROR);

    private final URI uri;
    private final String title;
    private final String defaultDetail;
    private final HttpStatus status;

    ProblemType(String slug, String title, String defaultDetail, HttpStatus status) {
        this.uri = URI.create("/problems/" + slug);
        this.title = title;
        this.defaultDetail = defaultDetail;
        this.status = status;
    }

    public URI uri() {
        return uri;
    }

    public String title() {
        return title;
    }

    public String defaultDetail() {
        return defaultDetail;
    }

    public HttpStatus status() {
        return status;
    }
}
