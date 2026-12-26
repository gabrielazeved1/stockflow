package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

// matriz do PRD 3.1 por endpoint e por perfil, qualquer endpoint novo precisa de uma linha aqui
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PermissionMatrixTests {

    private static final String API_PREFIX = "/api/v1/";
    private static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/v1/auth/login", "POST /api/v1/auth/refresh");

    private enum Profile { ADMIN, MANAGER, OPERATOR }

    private record Row(HttpMethod method, String pattern, boolean admin, boolean manager, boolean operator) {

        boolean allows(Profile profile) {
            return switch (profile) {
                case ADMIN -> admin;
                case MANAGER -> manager;
                case OPERATOR -> operator;
            };
        }

        String uri() {
            return pattern.replaceAll("\\{[^}]+}", "1");
        }

        String key() {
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

    private static final List<Row> MATRIX = List.of(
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
            adminOnly(HttpMethod.GET, "/api/v1/users/{id}"),
            adminOnly(HttpMethod.PUT, "/api/v1/users/{id}"),
            adminOnly(HttpMethod.PATCH, "/api/v1/users/{id}/status"),
            everyone(HttpMethod.GET, "/api/v1/users/me"),
            everyone(HttpMethod.PUT, "/api/v1/users/me/password"));

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
    }

    @ParameterizedTest(name = "{0} {1} como {2}")
    @MethodSource("rowsByProfile")
    void shouldApplyMatrixToEachProfile(HttpMethod method, String uri, Profile profile, boolean allowed) {
        var user = switch (profile) {
            case ADMIN -> users.admin();
            case MANAGER -> users.manager();
            case OPERATOR -> users.operator();
        };

        var result = mvc.method(method).uri(uri).with(tokens.bearer(user)).exchange();

        if (allowed) {
            assertThat(result.getResponse().getStatus()).isNotIn(401, 403);
        } else {
            assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
            assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/forbidden");
        }
    }

    @ParameterizedTest(name = "{0} {1} sem credencial válida")
    @MethodSource("rows")
    void shouldRejectMissingTamperedAndExpiredTokens(HttpMethod method, String uri) {
        var user = users.admin();

        assertUnauthorized(mvc.method(method).uri(uri).exchange());
        assertUnauthorized(mvc.method(method).uri(uri)
                .header(HttpHeaders.AUTHORIZATION, tamper(tokens.header(user))).exchange());
        assertUnauthorized(mvc.method(method).uri(uri)
                .header(HttpHeaders.AUTHORIZATION, tokens.expiredHeader(user)).exchange());
    }

    @Test
    void shouldCoverEveryMappedEndpointInMatrix() {
        var covered = new TreeSet<String>();
        MATRIX.forEach(row -> covered.add(row.key()));
        covered.addAll(PUBLIC_ENDPOINTS);

        var uncovered = new ArrayList<String>();
        handlerMapping.getHandlerMethods().keySet().forEach(info -> {
            var patterns = info.getPathPatternsCondition().getPatternValues();
            var methods = info.getMethodsCondition().getMethods();
            for (var pattern : patterns) {
                if (!pattern.startsWith(API_PREFIX)) {
                    continue;
                }
                for (var method : methods) {
                    var key = method + " " + pattern;
                    if (!covered.contains(key)) {
                        uncovered.add(key);
                    }
                }
            }
        });

        assertThat(uncovered).as("endpoints sem teste de perfil na matriz").isEmpty();
    }

    static Stream<Arguments> rows() {
        return MATRIX.stream().map(row -> Arguments.of(row.method(), row.uri()));
    }

    static Stream<Arguments> rowsByProfile() {
        return MATRIX.stream().flatMap(row -> Stream.of(Profile.values())
                .map(profile -> Arguments.of(row.method(), row.uri(), profile, row.allows(profile))));
    }

    // o último caractere da assinatura tem bits de preenchimento e pode decodificar igual, por isso troca o primeiro
    private static String tamper(String header) {
        var firstSignatureChar = header.lastIndexOf('.') + 1;
        var swapped = header.charAt(firstSignatureChar) == 'A' ? 'B' : 'A';
        return header.substring(0, firstSignatureChar) + swapped + header.substring(firstSignatureChar + 1);
    }

    private static void assertUnauthorized(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
    }
}
