package com.stockflow.support;

import java.util.List;
import java.util.Set;
import org.springframework.http.HttpMethod;

// matriz do PRD 3.1 por endpoint e por perfil, compartilhada pelos testes de permissão e de documentação
public final class PermissionMatrix {

    public static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/v1/auth/login", "POST /api/v1/auth/refresh");

    public enum Profile { ADMIN, MANAGER, OPERATOR }

    public record Row(HttpMethod method, String pattern, boolean admin, boolean manager, boolean operator) {

        public boolean allows(Profile profile) {
            return switch (profile) {
                case ADMIN -> admin;
                case MANAGER -> manager;
                case OPERATOR -> operator;
            };
        }

        public String uri() {
            return pattern.replaceAll("\\{[^}]+}", "1");
        }

        public String key() {
            return method + " " + pattern;
        }
    }

    private static Row everyone(HttpMethod method, String pattern) {
        return new Row(method, pattern, true, true, true);
    }

    private static Row management(HttpMethod method, String pattern) {
        return new Row(method, pattern, true, true, false);
    }

    private static Row adminOnly(HttpMethod method, String pattern) {
        return new Row(method, pattern, true, false, false);
    }

    public static final List<Row> MATRIX = List.of(
            management(HttpMethod.POST, "/api/v1/products"),
            everyone(HttpMethod.GET, "/api/v1/products/{id}"),
            everyone(HttpMethod.GET, "/api/v1/products"),
            management(HttpMethod.PUT, "/api/v1/products/{id}"),
            management(HttpMethod.PATCH, "/api/v1/products/{id}/status"),
            everyone(HttpMethod.GET, "/api/v1/categories"),
            management(HttpMethod.POST, "/api/v1/categories"),
            management(HttpMethod.PUT, "/api/v1/categories/{id}"),
            management(HttpMethod.PATCH, "/api/v1/categories/{id}/status"),
            everyone(HttpMethod.GET, "/api/v1/suppliers"),
            everyone(HttpMethod.GET, "/api/v1/suppliers/{id}"),
            management(HttpMethod.POST, "/api/v1/suppliers"),
            management(HttpMethod.PUT, "/api/v1/suppliers/{id}"),
            management(HttpMethod.PATCH, "/api/v1/suppliers/{id}/status"),
            everyone(HttpMethod.POST, "/api/v1/stock-movements/inbound"),
            everyone(HttpMethod.POST, "/api/v1/stock-movements/outbound"),
            management(HttpMethod.POST, "/api/v1/stock-movements/adjustments"),
            everyone(HttpMethod.GET, "/api/v1/stock-movements"),
            everyone(HttpMethod.GET, "/api/v1/stock-movements/{id}"),
            everyone(HttpMethod.GET, "/api/v1/inventory"),
            everyone(HttpMethod.GET, "/api/v1/inventory/{productId}"),
            everyone(HttpMethod.POST, "/api/v1/auth/logout"),
            adminOnly(HttpMethod.POST, "/api/v1/users"),
            adminOnly(HttpMethod.GET, "/api/v1/users"),
            adminOnly(HttpMethod.GET, "/api/v1/audit-logs"),
            management(HttpMethod.GET, "/api/v1/dashboard"),
            adminOnly(HttpMethod.GET, "/api/v1/users/{id}"),
            adminOnly(HttpMethod.PUT, "/api/v1/users/{id}"),
            adminOnly(HttpMethod.PATCH, "/api/v1/users/{id}/status"),
            everyone(HttpMethod.GET, "/api/v1/users/me"),
            everyone(HttpMethod.PUT, "/api/v1/users/me/password"));

    private PermissionMatrix() {
    }
}
