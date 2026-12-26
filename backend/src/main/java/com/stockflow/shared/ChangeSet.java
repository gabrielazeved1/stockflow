package com.stockflow.shared;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class ChangeSet {

    private final Map<String, Object> changes = new LinkedHashMap<>();

    public ChangeSet change(String field, Object from, Object to) {
        if (!sameValue(from, to)) {
            var entry = new LinkedHashMap<String, Object>();
            entry.put("from", printable(from));
            entry.put("to", printable(to));
            changes.put(field, entry);
        }
        return this;
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(changes);
    }

    // compareTo porque 10.0 e 10.00 são o mesmo preço
    private static boolean sameValue(Object from, Object to) {
        if (from instanceof BigDecimal a && to instanceof BigDecimal b) {
            return a.compareTo(b) == 0;
        }
        return Objects.equals(from, to);
    }

    // texto sem notação científica e sem zeros à direita, para não perder precisão no jsonb
    private static Object printable(Object value) {
        if (value instanceof BigDecimal number) {
            return number.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        return value;
    }
}
