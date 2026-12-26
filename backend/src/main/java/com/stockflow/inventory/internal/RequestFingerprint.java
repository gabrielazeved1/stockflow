package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class RequestFingerprint {

    private RequestFingerprint() {
    }

    static String of(MovementType type, long productId, BigDecimal quantity, MovementReason reason,
            BigDecimal unitCost, String notes, Long supplierId) {
        var canonical = new StringBuilder();
        for (var field : new String[] {type.name(), Long.toString(productId), plain(quantity), reason.name(),
                plain(unitCost), notes}) {
            append(canonical, field);
        }
        // só entra quando informado, senão o hash das movimentações já gravadas deixaria de bater (research R7)
        if (supplierId != null) {
            append(canonical, supplierId.toString());
        }
        return sha256(canonical.toString());
    }

    // prefixo de tamanho evita que dois pedidos diferentes gerem o mesmo texto canônico
    private static void append(StringBuilder canonical, String field) {
        canonical.append(field == null ? "-" : field.length() + ":" + field).append(';');
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private static String sha256(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 indisponível na JVM", ex);
        }
    }
}
