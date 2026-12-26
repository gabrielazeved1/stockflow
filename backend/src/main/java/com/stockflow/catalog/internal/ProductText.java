package com.stockflow.catalog.internal;

final class ProductText {

    private ProductText() {
    }

    // texto opcional em branco vale o mesmo que ausente
    static String optional(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return text.trim();
    }
}
