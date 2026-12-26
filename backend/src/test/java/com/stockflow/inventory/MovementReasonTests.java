package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class MovementReasonTests {

    @Test
    void shouldMapEachReasonToItsMovementType() {
        var expected = Map.of(
                MovementType.INBOUND, EnumSet.of(MovementReason.PURCHASE, MovementReason.CUSTOMER_RETURN),
                MovementType.OUTBOUND, EnumSet.of(MovementReason.SALE, MovementReason.LOSS, MovementReason.DAMAGE,
                        MovementReason.INTERNAL_USE, MovementReason.RETURN_TO_SUPPLIER),
                MovementType.ADJUSTMENT, EnumSet.of(MovementReason.INVENTORY_COUNT));

        Map<MovementType, Set<MovementReason>> actual = Arrays.stream(MovementReason.values())
                .collect(Collectors.groupingBy(MovementReason::type, Collectors.toSet()));

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void shouldAcceptOnlyReasonsOfTheSameType() {
        assertThat(MovementReason.SALE.belongsTo(MovementType.OUTBOUND)).isTrue();
        assertThat(MovementReason.SALE.belongsTo(MovementType.INBOUND)).isFalse();
        assertThat(MovementReason.INVENTORY_COUNT.belongsTo(MovementType.ADJUSTMENT)).isTrue();
        assertThat(MovementReason.PURCHASE.belongsTo(MovementType.ADJUSTMENT)).isFalse();
    }

    @Test
    void shouldRequireSupplierOnlyForPurchaseAndReturnToSupplier() {
        var requiring = Arrays.stream(MovementReason.values()).filter(MovementReason::requiresSupplier)
                .collect(Collectors.toSet());

        assertThat(requiring).containsExactlyInAnyOrder(MovementReason.PURCHASE, MovementReason.RETURN_TO_SUPPLIER);
    }
}
