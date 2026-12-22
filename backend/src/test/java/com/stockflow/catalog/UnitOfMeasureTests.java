package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class UnitOfMeasureTests {

    @ParameterizedTest
    @EnumSource(names = {"UN", "CX", "PCT"})
    void shouldAcceptOnlyWholeQuantitiesForCountableUnits(UnitOfMeasure unit) {
        assertThat(unit.fractional()).isFalse();
        assertThat(unit.accepts(new BigDecimal("1"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("1.0"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("1.000"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("1.5"))).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"KG", "L", "M"})
    void shouldAcceptUpToThreeDecimalsForFractionalUnits(UnitOfMeasure unit) {
        assertThat(unit.fractional()).isTrue();
        assertThat(unit.accepts(new BigDecimal("0.125"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("2.5000"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("0.0005"))).isFalse();
    }

    @ParameterizedTest
    @EnumSource
    void shouldRejectMoreThanElevenIntegerDigits(UnitOfMeasure unit) {
        assertThat(unit.accepts(new BigDecimal("99999999999"))).isTrue();
        assertThat(unit.accepts(new BigDecimal("100000000000"))).isFalse();
    }
}
