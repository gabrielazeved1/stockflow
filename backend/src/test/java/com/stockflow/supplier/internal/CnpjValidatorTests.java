package com.stockflow.supplier.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.support.TestSuppliers;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CnpjValidatorTests {

    private final ValidCnpjValidator validator = new ValidCnpjValidator();

    @ParameterizedTest
    @ValueSource(strings = {"11.222.333/0001-81", "11222333000181", " 11.222.333/0001-81 ", "11 222 333 0001 81"})
    void shouldAcceptValidCnpjWithOrWithoutPunctuation(String cnpj) {
        assertThat(validator.isValid(cnpj, null)).isTrue();
    }

    @Test
    void shouldAcceptMissingCnpjBecauseTheFieldIsOptional() {
        assertThat(validator.isValid(null, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "11222333000182",
            "11222333000191",
            "00000000000000",
            "11111111111111",
            "99999999999999",
            "1122233300018",
            "112223330001811",
            "1122233300018A",
            "ABCDEFGHIJKLMN",
            "11.222.333/0001-8"
    })
    void shouldRejectInvalidCnpj(String cnpj) {
        assertThat(validator.isValid(cnpj, null)).isFalse();
    }

    // o request já troca texto em branco por nulo, então o que chega aqui vazio é erro
    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {"   ", "../-"})
    void shouldRejectTextWithoutDigits(String cnpj) {
        assertThat(validator.isValid(cnpj, null)).isFalse();
    }

    @RepeatedTest(20)
    void shouldAcceptEveryCnpjGeneratedByTheTestHelper() {
        assertThat(validator.isValid(TestSuppliers.randomCnpj(), null)).isTrue();
    }
}
