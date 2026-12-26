package com.stockflow.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

// bcrypt só lê os 72 primeiros bytes, então o limite é em bytes e o mínimo em caracteres (research R6)
class ValidPasswordValidatorTests {

    private static final jakarta.validation.ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    private record Candidate(@ValidPassword String password) {
    }

    @AfterAll
    static void closeFactory() {
        FACTORY.close();
    }

    @Test
    void shouldRejectNineCharacters() {
        assertThat(isValid("a".repeat(9))).isFalse();
    }

    @Test
    void shouldAcceptTenCharacters() {
        assertThat(isValid("a".repeat(10))).isTrue();
    }

    @Test
    void shouldAcceptTenEmojisEvenThoughTheyUseFortyBytes() {
        assertThat(isValid("😀".repeat(10))).isTrue();
    }

    @Test
    void shouldAcceptExactlySeventyTwoBytes() {
        assertThat(isValid("é".repeat(36))).isTrue();
    }

    @Test
    void shouldRejectSeventyFourBytes() {
        assertThat(isValid("é".repeat(37))).isFalse();
    }

    @Test
    void shouldRejectNull() {
        assertThat(isValid(null)).isFalse();
    }

    private static boolean isValid(String password) {
        return VALIDATOR.validate(new Candidate(password)).isEmpty();
    }
}
