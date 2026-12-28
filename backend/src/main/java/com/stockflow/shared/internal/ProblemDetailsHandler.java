package com.stockflow.shared.internal;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException.Reference;
import tools.jackson.databind.exc.MismatchedInputException;

@RestControllerAdvice
class ProblemDetailsHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsHandler.class);
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final URI ABOUT_BLANK = URI.create("about:blank");

    private static final Map<Integer, ProblemType> BY_STATUS = Map.of(
            400, ProblemType.VALIDATION_ERROR,
            401, ProblemType.UNAUTHORIZED,
            403, ProblemType.FORBIDDEN,
            404, ProblemType.NOT_FOUND,
            500, ProblemType.INTERNAL_ERROR);

    record FieldViolation(String field, String message) {
    }

    @ExceptionHandler(DomainException.class)
    ResponseEntity<ProblemDetail> handleDomain(DomainException ex, HttpServletRequest request) {
        var problem = problemOf(ex.type(), ex.getMessage(), request);
        ex.properties().forEach(problem::setProperty);
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> handleOptimisticLock(HttpServletRequest request) {
        var type = ProblemType.CONCURRENT_MODIFICATION;
        return ResponseEntity.status(type.status()).body(problemOf(type, type.defaultDetail(), request));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("erro inesperado em {}", request.getRequestURI(), ex);
        var type = ProblemType.INTERNAL_ERROR;
        return ResponseEntity.status(type.status()).body(problemOf(type, type.defaultDetail(), request));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var violations = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldViolation(error.getField(), error.getDefaultMessage()))
                .toList();
        return validationProblem(ex, violations, headers, status, request);
    }

    // valor que o jackson recusa (enum, número) nunca chega ao bean validation, então o campo é lido do caminho do erro
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.getCause() instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            var field = mismatch.getPath().stream()
                    .map(Reference::getPropertyName)
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("."));
            if (!field.isBlank()) {
                return validationProblem(ex, List.of(new FieldViolation(field, "valor inválido")), headers, status,
                        request);
            }
        }
        return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }

    // parâmetro de consulta que não converte (data inválida, por exemplo) também aponta o campo
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        var field = ex instanceof MethodArgumentTypeMismatchException argument ? argument.getName()
                : ex.getPropertyName();
        if (field == null) {
            return super.handleTypeMismatch(ex, headers, status, request);
        }
        return validationProblem(ex, List.of(new FieldViolation(field, "valor inválido")), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var violations = ex.getParameterValidationResults().stream()
                .flatMap(result -> {
                    var header = result.getMethodParameter().getParameterAnnotation(RequestHeader.class);
                    var field = header != null ? header.value() : result.getMethodParameter().getParameterName();
                    return result.getResolvableErrors().stream()
                            .map(error -> new FieldViolation(field, error.getDefaultMessage()));
                })
                .toList();
        return validationProblem(ex, violations, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(ServletRequestBindingException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var type = ex instanceof MissingRequestHeaderException missing
                && IDEMPOTENCY_HEADER.equalsIgnoreCase(missing.getHeaderName())
                ? ProblemType.MISSING_IDEMPOTENCY_KEY
                : ProblemType.VALIDATION_ERROR;
        var problem = ProblemDetail.forStatusAndDetail(type.status(), type.defaultDetail());
        problem.setType(type.uri());
        problem.setTitle(type.title());
        return handleExceptionInternal(ex, problem, headers, type.status(), request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        var resolved = body == null && ex instanceof ErrorResponse errorResponse ? errorResponse.getBody() : body;
        if (resolved instanceof ProblemDetail problem && isUntyped(problem)) {
            catalogTypeFor(statusCode).ifPresent(type -> {
                problem.setType(type.uri());
                problem.setTitle(type.title());
                problem.setDetail(type.defaultDetail());
            });
        }
        return super.handleExceptionInternal(ex, resolved, headers, statusCode, request);
    }

    private ResponseEntity<Object> validationProblem(Exception ex, List<FieldViolation> violations,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var type = ProblemType.VALIDATION_ERROR;
        var problem = ProblemDetail.forStatusAndDetail(type.status(), type.defaultDetail());
        problem.setType(type.uri());
        problem.setTitle(type.title());
        problem.setProperty("errors", violations);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    private static ProblemDetail problemOf(ProblemType type, String detail, HttpServletRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(type.status(), detail);
        problem.setType(type.uri());
        problem.setTitle(type.title());
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    // o spring 7 deixa type nulo por padrão, versões anteriores usavam about:blank
    private static boolean isUntyped(ProblemDetail problem) {
        return problem.getType() == null || ABOUT_BLANK.equals(problem.getType());
    }

    private static Optional<ProblemType> catalogTypeFor(HttpStatusCode status) {
        return Optional.ofNullable(BY_STATUS.get(status.value()));
    }
}
