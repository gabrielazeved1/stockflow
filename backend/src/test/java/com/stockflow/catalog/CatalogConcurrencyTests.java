package com.stockflow.catalog;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestCategories;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class CatalogConcurrencyTests {

    private static final int CREATIONS = 5;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RestClient manager;
    private TestCategories categories;

    @BeforeEach
    void setUp() {
        manager = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.set(HttpHeaders.AUTHORIZATION,
                        tokens.header(new TestUsers(jdbc).manager())))
                .build();
        categories = new TestCategories(manager, jdbc);
    }

    @RepeatedTest(10)
    void ct11ShouldNeverLeaveActiveSubcategoryUnderInactiveRoot() throws Exception {
        var rootId = categories.createRoot();

        var responses = ConcurrentRequests.fire(1 + CREATIONS, i -> i == 0
                ? manager.patch().uri("/api/v1/categories/{id}/status", rootId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": false}")
                : manager.post().uri("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"name\": \"Sub %s\", \"parentId\": %d}".formatted(UUID.randomUUID(), rootId)));

        var deactivation = responses.getFirst();
        var creations = responses.subList(1, responses.size());
        assertThat(countStatus(creations, 201) + countStatus(creations, 422)).as(responses.toString())
                .isEqualTo(CREATIONS);
        var activeChildren = jdbc.sql("SELECT count(*) FROM categories WHERE parent_id = :id AND active")
                .param("id", rootId).query(Long.class).single();
        var rootActive = jdbc.sql("SELECT active FROM categories WHERE id = :id")
                .param("id", rootId).query(Boolean.class).single();
        // a desativação só passa antes de qualquer subcategoria ativa, e depois dela nenhuma criação passa
        if (deactivation.status() == 200) {
            assertThat(rootActive).isFalse();
            assertThat(activeChildren).isZero();
            assertThat(countStatus(creations, 201)).isZero();
        } else {
            assertThat(deactivation.status()).as(responses.toString()).isEqualTo(422);
            assertThat(rootActive).isTrue();
            assertThat(activeChildren).isEqualTo(CREATIONS);
        }
    }

    @RepeatedTest(10)
    void ct11ShouldNeverBuildThreeLevels() throws Exception {
        var rootId = categories.createRoot();
        var newParentId = categories.createRoot();
        var name = jdbc.sql("SELECT name FROM categories WHERE id = :id").param("id", rootId)
                .query(String.class).single();

        var responses = ConcurrentRequests.fire(1 + CREATIONS, i -> i == 0
                ? manager.put().uri("/api/v1/categories/{id}", rootId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"name\": \"%s\", \"parentId\": %d, \"version\": 0}".formatted(name, newParentId))
                : manager.post().uri("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"name\": \"Sub %s\", \"parentId\": %d}".formatted(UUID.randomUUID(), rootId)));

        var move = responses.getFirst();
        var creations = responses.subList(1, responses.size());
        assertThat(countStatus(creations, 201) + countStatus(creations, 422)).as(responses.toString())
                .isEqualTo(CREATIONS);
        var children = jdbc.sql("SELECT count(*) FROM categories WHERE parent_id = :id")
                .param("id", rootId).query(Long.class).single();
        var rootHasParent = jdbc.sql("SELECT parent_id IS NOT NULL FROM categories WHERE id = :id")
                .param("id", rootId).query(Boolean.class).single();
        // ou a raiz ganha pai e não pode ter filhas, ou ganha filhas e o pai é recusado
        assertThat(rootHasParent && children > 0).as(responses.toString()).isFalse();
        if (move.status() == 200) {
            assertThat(rootHasParent).isTrue();
            assertThat(countStatus(creations, 201)).isZero();
        } else {
            assertThat(move.status()).as(responses.toString()).isEqualTo(422);
            assertThat(children).isEqualTo(CREATIONS);
        }
    }

    @RepeatedTest(10)
    void ct10ShouldNeverLeaveActiveProductInInactiveCategory() throws Exception {
        var categoryId = categories.createRoot();

        var responses = ConcurrentRequests.fire(1 + CREATIONS, i -> i == 0
                ? manager.patch().uri("/api/v1/categories/{id}/status", categoryId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": false}")
                : manager.post().uri("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"sku\": \"CT10-%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                                .formatted(UUID.randomUUID().toString().substring(0, 12).toUpperCase(), categoryId)));

        var deactivation = responses.getFirst();
        var creations = responses.subList(1, responses.size());
        assertThat(countStatus(creations, 201) + countStatus(creations, 422)).as(responses.toString())
                .isEqualTo(CREATIONS);
        var activeProducts = jdbc.sql("SELECT count(*) FROM products WHERE category_id = :id AND active")
                .param("id", categoryId).query(Long.class).single();
        var categoryActive = jdbc.sql("SELECT active FROM categories WHERE id = :id")
                .param("id", categoryId).query(Boolean.class).single();
        // a desativação só passa antes de qualquer produto ativo, e depois dela nenhuma criação passa
        if (deactivation.status() == 200) {
            assertThat(categoryActive).isFalse();
            assertThat(activeProducts).isZero();
            assertThat(countStatus(creations, 201)).isZero();
        } else {
            assertThat(deactivation.status()).as(responses.toString()).isEqualTo(422);
            assertThat(categoryActive).isTrue();
            assertThat(activeProducts).isEqualTo(CREATIONS);
        }
    }

    @RepeatedTest(10)
    void ct10ShouldNeverReactivateProductIntoInactiveCategory() throws Exception {
        var categoryId = categories.createRoot();
        var productId = productIn(categoryId);
        assertThat(manager.patch().uri("/api/v1/products/{id}/status", productId)
                .contentType(MediaType.APPLICATION_JSON).body("{\"active\": false}")
                .retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(200);

        var responses = ConcurrentRequests.fire(2, i -> i == 0
                ? manager.patch().uri("/api/v1/categories/{id}/status", categoryId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": false}")
                : manager.patch().uri("/api/v1/products/{id}/status", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": true}"));

        var productActive = jdbc.sql("SELECT active FROM products WHERE id = :id")
                .param("id", productId).query(Boolean.class).single();
        var categoryActive = jdbc.sql("SELECT active FROM categories WHERE id = :id")
                .param("id", categoryId).query(Boolean.class).single();
        // o produto estava inativo, então a desativação passa sempre, e a reativação só se vier antes dela
        assertThat(productActive && !categoryActive).as(responses.toString()).isFalse();
        assertThat(countStatus(responses, 200) + countStatus(responses, 422)).as(responses.toString()).isEqualTo(2);
    }

    private long productIn(long categoryId) {
        var sku = "CT10-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        manager.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                        .formatted(sku, categoryId))
                .retrieve().toBodilessEntity();
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }
}
