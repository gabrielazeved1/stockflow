package com.stockflow.supplier.internal;

final class SupplierText {

    private SupplierText() {
    }

    // texto opcional em branco vale o mesmo que ausente
    static String optional(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return text.trim();
    }

    static String cnpj(String text) {
        var trimmed = optional(text);
        return trimmed == null ? null : trimmed.replaceAll("[.\\-/\\s]", "");
    }
}
