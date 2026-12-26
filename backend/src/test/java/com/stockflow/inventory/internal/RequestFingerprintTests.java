package com.stockflow.inventory.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RequestFingerprintTests {

    private static String sale(long productId, String quantity, String notes) {
        return RequestFingerprint.of(MovementType.OUTBOUND, productId, new BigDecimal(quantity),
                MovementReason.SALE, null, notes, null);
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
                MovementReason.PURCHASE, new BigDecimal("12.5000"), null, null);
        var sameCost = RequestFingerprint.of(MovementType.INBOUND, 1, BigDecimal.TEN,
                MovementReason.PURCHASE, new BigDecimal("12.5"), null, null);
        assertThat(withCost).isEqualTo(sameCost);
    }

    @Test
    void shouldDifferWhenAnyFieldDiffers() {
        var base = sale(1, "2", "balcão");

        assertThat(sale(2, "2", "balcão")).isNotEqualTo(base);
        assertThat(sale(1, "3", "balcão")).isNotEqualTo(base);
        assertThat(sale(1, "2", "vitrine")).isNotEqualTo(base);
        assertThat(RequestFingerprint.of(MovementType.OUTBOUND, 1, new BigDecimal("2"),
                MovementReason.LOSS, null, "balcão", null)).isNotEqualTo(base);
    }

    @Test
    void shouldBeStableWithNullFieldsAndDistinguishNullFromEmpty() {
        assertThat(sale(1, "2", null)).isEqualTo(sale(1, "2", null));
        assertThat(sale(1, "2", null)).isNotEqualTo(sale(1, "2", ""));
    }

    @Test
    void shouldNotConfuseFieldBoundaries() {
        var a = RequestFingerprint.of(MovementType.OUTBOUND, 1, BigDecimal.ONE, MovementReason.SALE, null, "x|y", null);
        var b = RequestFingerprint.of(MovementType.OUTBOUND, 1, BigDecimal.ONE, MovementReason.SALE, null, "x", null);

        assertThat(a).isNotEqualTo(b);
    }

    // hashes calculados antes do fornecedor existir: os já gravados em stock_movements precisam continuar reproduzíveis
    @Test
    void shouldKeepHashesOfRequestsRecordedBeforeSuppliers() {
        var sale = RequestFingerprint.of(MovementType.OUTBOUND, 7, new BigDecimal("2.5"), MovementReason.SALE, null,
                "balcão", null);
        var purchase = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN, MovementReason.PURCHASE,
                new BigDecimal("12.5"), null, null);

        assertThat(sale).isEqualTo("d6ff066912ee3df839628cd83d13aa43785dc4b5a577dfc5d7b5024f1f574fa7");
        assertThat(purchase).isEqualTo("61d9d6fdda36663da789cf92866269338e2fd275564e4051fafb250c4161b261");
    }

    @Test
    void shouldDifferWhenSupplierDiffers() {
        var withSupplier1 = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN, MovementReason.PURCHASE,
                BigDecimal.ONE, null, 1L);
        var withSupplier2 = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN, MovementReason.PURCHASE,
                BigDecimal.ONE, null, 2L);
        var withoutSupplier = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN, MovementReason.PURCHASE,
                BigDecimal.ONE, null, null);

        assertThat(withSupplier1).isNotEqualTo(withSupplier2).isNotEqualTo(withoutSupplier);
        assertThat(withSupplier2).isNotEqualTo(withoutSupplier);
    }

    @Test
    void shouldNotConfuseSupplierWithNotes() {
        var supplierOnly = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN, MovementReason.PURCHASE,
                BigDecimal.ONE, null, 12L);
        var notesLookingLikeSupplier = RequestFingerprint.of(MovementType.INBOUND, 7, BigDecimal.TEN,
                MovementReason.PURCHASE, BigDecimal.ONE, "12", null);

        assertThat(supplierOnly).isNotEqualTo(notesLookingLikeSupplier);
    }
}
