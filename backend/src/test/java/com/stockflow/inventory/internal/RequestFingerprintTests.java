package com.stockflow.inventory.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RequestFingerprintTests {

    private static String sale(long productId, String quantity, String notes) {
        return RequestFingerprint.of(MovementType.OUTBOUND, productId, new BigDecimal(quantity),
                MovementReason.SALE, null, notes);
    }

    @Test
    void shouldProduceTheSameSha256ForTheSameRequest() {
        var hash = sale(1, "2", "balcão");

        assertThat(hash).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(sale(1, "2", "balcão")).isEqualTo(hash);
    }

    @Test
    void shouldIgnoreTrailingZerosInQuantityAndCost() {
        assertThat(sale(1, "2.000", null)).isEqualTo(sale(1, "2", null));

        var withCost = RequestFingerprint.of(MovementType.INBOUND, 1, BigDecimal.TEN,
                MovementReason.PURCHASE, new BigDecimal("12.5000"), null);
        var sameCost = RequestFingerprint.of(MovementType.INBOUND, 1, BigDecimal.TEN,
                MovementReason.PURCHASE, new BigDecimal("12.5"), null);
        assertThat(withCost).isEqualTo(sameCost);
    }

    @Test
    void shouldDifferWhenAnyFieldDiffers() {
        var base = sale(1, "2", "balcão");

        assertThat(sale(2, "2", "balcão")).isNotEqualTo(base);
        assertThat(sale(1, "3", "balcão")).isNotEqualTo(base);
        assertThat(sale(1, "2", "vitrine")).isNotEqualTo(base);
        assertThat(RequestFingerprint.of(MovementType.OUTBOUND, 1, new BigDecimal("2"),
                MovementReason.LOSS, null, "balcão")).isNotEqualTo(base);
    }

    @Test
    void shouldBeStableWithNullFieldsAndDistinguishNullFromEmpty() {
        assertThat(sale(1, "2", null)).isEqualTo(sale(1, "2", null));
        assertThat(sale(1, "2", null)).isNotEqualTo(sale(1, "2", ""));
    }

    @Test
    void shouldNotConfuseFieldBoundaries() {
        var a = RequestFingerprint.of(MovementType.OUTBOUND, 1, BigDecimal.ONE, MovementReason.SALE, null, "x|y");
        var b = RequestFingerprint.of(MovementType.OUTBOUND, 1, BigDecimal.ONE, MovementReason.SALE, null, "x");

        assertThat(a).isNotEqualTo(b);
    }
}
