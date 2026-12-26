package com.stockflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = ProblemDetailsHandlerTests.ProbeController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ProblemDetailsHandlerTests.ProbeController.class)
class ProblemDetailsHandlerTests {

    @Autowired
    private MockMvcTester mvc;

    @Test
    void shouldConvertDomainExceptionIntoProblemDetail() {
        var result = mvc.get().uri("/probe/domain").exchange();

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/insufficient-stock");
        assertThat(result).bodyJson().extractingPath("$.title").isEqualTo("Saldo insuficiente");
        assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo("saldo disponível 1");
        assertThat(result).bodyJson().extractingPath("$.available").isEqualTo(1);
    }

    @Test
    void shouldListInvalidFieldsOnValidationError() {
        var result = mvc.post().uri("/probe/validation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\"}")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("name");
        assertThat(result).bodyJson().extractingPath("$.errors[0].message").isEqualTo("não deve estar em branco");
    }

    @Test
    void shouldNameTheFieldWhenAnEnumValueIsNotAccepted() throws Exception {
        var result = mvc.post().uri("/probe/enum")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"INEXISTENTE\"}")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("kind");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("com.stockflow");
    }

    @Test
    void shouldReportMalformedJsonWithoutFieldList() {
        var result = mvc.post().uri("/probe/enum")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{kind:")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().doesNotHavePath("$.errors");
    }

    @Test
    void shouldReportMissingIdempotencyKey() {
        var result = mvc.get().uri("/probe/idempotent").exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/missing-idempotency-key");
    }

    @Test
    void shouldReportOptimisticLockConflict() {
        var result = mvc.get().uri("/probe/optimistic-lock").exchange();

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/concurrent-modification");
    }

    @Test
    void shouldHideInternalDetailsOnUnexpectedError() throws Exception {
        var result = mvc.get().uri("/probe/unexpected").exchange();

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/internal-error");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("segredo")
                .doesNotContain("IllegalStateException")
                .doesNotContain("at com.stockflow");
    }

    @Test
    void shouldMapFrameworkNotFoundToCatalogType() {
        var result = mvc.get().uri("/rota-inexistente").exchange();

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    record ProbeRequest(@NotBlank String name) {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/domain")
        void domain() {
            throw new DomainException(ProblemType.INSUFFICIENT_STOCK, "saldo disponível 1", Map.of("available", 1));
        }

        @PostMapping("/probe/validation")
        void validation(@Valid @RequestBody ProbeRequest request) {
        }

        @PostMapping("/probe/enum")
        void enumField(@RequestBody ProbeEnumRequest request) {
        }

        @GetMapping("/probe/idempotent")
        void idempotent(@RequestHeader("Idempotency-Key") String key) {
        }

        @GetMapping("/probe/optimistic-lock")
        void optimisticLock() {
            throw new ObjectOptimisticLockingFailureException(Object.class, 1L);
        }

        @GetMapping("/probe/unexpected")
        void unexpected() {
            throw new IllegalStateException("segredo interno");
        }
    }

    enum ProbeKind { A, B }

    record ProbeEnumRequest(ProbeKind kind) {
    }
}
