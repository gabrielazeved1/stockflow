package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryControllerTests {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor manager;
    private RequestPostProcessor operator;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        manager = tokens.bearer(users.manager());
        operator = tokens.bearer(users.operator());
    }

    // cadastro

    @Test
    void shouldCreateRootCategory() {
        var name = uniqueName();

        var result = create(name, null, manager);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        var id = idOf(name);
        assertThat(result).headers().hasValue("Location", "http://localhost/api/v1/categories/" + id);
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo(name);
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.parentId").isNull();
        assertThat(result).bodyJson().extractingPath("$.children").asList().isEmpty();
    }

    @Test
    void shouldCreateSubcategoryUnderActiveRoot() {
        var rootId = createdId(uniqueName(), null);
        var name = uniqueName();

        var result = create(name, rootId, manager);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.parentId").isEqualTo(rootId.intValue());
        assertThat(parentOf(idOf(name))).isEqualTo(rootId);
    }

    @Test
    void shouldTrimCategoryName() {
        var name = uniqueName();

        assertThat(create("  " + name + "  ", null, manager)).hasStatus(HttpStatus.CREATED);

        assertThat(idOf(name)).isNotNull();
    }

    @Test
    void shouldRejectInvalidCategoryName() {
        assertThat(post("{\"name\": \"   \"}", manager)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post("{\"name\": \"" + "a".repeat(121) + "\"}", manager)).hasStatus(HttpStatus.BAD_REQUEST);
        var result = post("{}", manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("name");
    }

    @Test
    void shouldReturnNotFoundWhenParentDoesNotExist() {
        var result = create(uniqueName(), Long.MAX_VALUE, manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    @Test
    void shouldRejectThirdLevel() {
        var rootId = createdId(uniqueName(), null);
        var childId = createdId(uniqueName(), rootId);

        var result = create(uniqueName(), childId, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
    }

    @Test
    void shouldRejectInactiveParent() {
        var rootId = createdId(uniqueName(), null);
        deactivateInDatabase(rootId);

        var result = create(uniqueName(), rootId, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @Test
    void shouldRejectSiblingWithSameNameIgnoringCaseAndAccents() {
        var rootId = createdId(uniqueName(), null);
        var token = UUID.randomUUID().toString().substring(0, 8);
        createdId("Bebidas " + token, rootId);

        var result = create("BÉBIDAS " + token.toUpperCase(), rootId, manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    @Test
    void shouldAcceptSameNameUnderDifferentRoots() {
        var firstRoot = createdId(uniqueName(), null);
        var secondRoot = createdId(uniqueName(), null);
        var name = uniqueName();

        assertThat(create(name, firstRoot, manager)).hasStatus(HttpStatus.CREATED);
        assertThat(create(name, secondRoot, manager)).hasStatus(HttpStatus.CREATED);
    }

    // edição

    @Test
    void shouldRenameCategoryAndAdvanceVersion() {
        var name = uniqueName();
        var id = createdId(name, null);
        var newName = uniqueName();

        var result = update(id, newName, null, 0, manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo(newName);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(1);
        assertThat(versionOf(id)).isEqualTo(1);
    }

    @Test
    void shouldKeepVersionWhenNothingChanges() {
        var name = uniqueName();
        var id = createdId(name, null);

        var result = update(id, name, null, 0, manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
        assertThat(versionOf(id)).isZero();
    }

    @Test
    void shouldRequireVersionToUpdate() {
        var id = createdId(uniqueName(), null);

        var result = put(id, "{\"name\": \"" + uniqueName() + "\"}", manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("version");
    }

    @Test
    void shouldRejectUpdateWithStaleVersion() {
        var id = createdId(uniqueName(), null);
        assertThat(update(id, uniqueName(), null, 0, manager)).hasStatusOk();

        var result = update(id, uniqueName(), null, 0, manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/concurrent-modification");
    }

    @Test
    void shouldRejectParentForRootThatHasChildren() {
        var rootId = createdId(uniqueName(), null);
        createdId(uniqueName(), rootId);
        var otherRoot = createdId(uniqueName(), null);

        var result = update(rootId, nameOf(rootId), otherRoot, 0, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(parentOf(rootId)).isNull();
    }

    @Test
    void shouldRejectCategoryAsItsOwnParent() {
        var id = createdId(uniqueName(), null);

        var result = update(id, nameOf(id), id, 0, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    void shouldRejectMoveUnderInactiveParent() {
        var id = createdId(uniqueName(), null);
        var inactiveRoot = createdId(uniqueName(), null);
        deactivateInDatabase(inactiveRoot);

        var result = update(id, nameOf(id), inactiveRoot, 0, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @Test
    void shouldRejectMoveUnderSubcategory() {
        var rootId = createdId(uniqueName(), null);
        var childId = createdId(uniqueName(), rootId);
        var id = createdId(uniqueName(), null);

        var result = update(id, nameOf(id), childId, 0, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
    }

    @Test
    void shouldRejectRenameToSiblingName() {
        var rootId = createdId(uniqueName(), null);
        var siblingName = uniqueName();
        createdId(siblingName, rootId);
        var id = createdId(uniqueName(), rootId);

        var result = update(id, siblingName, rootId, 0, manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    @Test
    void shouldMoveCategoryWithoutChildrenUnderAnotherRoot() {
        var id = createdId(uniqueName(), null);
        var rootId = createdId(uniqueName(), null);

        var result = update(id, nameOf(id), rootId, 0, manager);

        assertThat(result).hasStatusOk();
        assertThat(parentOf(id)).isEqualTo(rootId);
    }

    @Test
    void shouldTurnSubcategoryIntoRoot() {
        var rootId = createdId(uniqueName(), null);
        var childId = createdId(uniqueName(), rootId);

        var result = update(childId, nameOf(childId), null, 0, manager);

        assertThat(result).hasStatusOk();
        assertThat(parentOf(childId)).isNull();
    }

    @Test
    void shouldReturnNotFoundWhenUpdatingUnknownCategory() {
        var result = update(Long.MAX_VALUE, uniqueName(), null, 0, manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
    }

    // status

    @Test
    void shouldDeactivateCategoryWithoutActiveChildren() {
        var id = createdId(uniqueName(), null);

        var result = changeStatus(id, false, manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(false);
        assertThat(isActive(id)).isFalse();
    }

    @Test
    void shouldRejectDeactivationWhileChildIsActive() {
        var rootId = createdId(uniqueName(), null);
        createdId(uniqueName(), rootId);

        var result = changeStatus(rootId, false, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(isActive(rootId)).isTrue();
    }

    @Test
    void shouldDeactivateChildThenRoot() {
        var rootId = createdId(uniqueName(), null);
        var childId = createdId(uniqueName(), rootId);

        assertThat(changeStatus(childId, false, manager)).hasStatusOk();
        assertThat(changeStatus(rootId, false, manager)).hasStatusOk();

        assertThat(isActive(rootId)).isFalse();
    }

    @Test
    void shouldRejectDeactivationWhileCategoryHasActiveProduct() {
        var id = createdId(uniqueName(), null);
        insertProduct(id, true);

        var result = changeStatus(id, false, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldDeactivateCategoryThatOnlyHasInactiveProducts() {
        var id = createdId(uniqueName(), null);
        var productId = insertProduct(id, false);

        var result = changeStatus(id, false, manager);

        assertThat(result).hasStatusOk();
        assertThat(isActive(id)).isFalse();
        assertThat(jdbc.sql("SELECT category_id FROM products WHERE id = :id").param("id", productId)
                .query(Long.class).single()).isEqualTo(id);
    }

    @Test
    void shouldReactivateRoot() {
        var id = createdId(uniqueName(), null);
        assertThat(changeStatus(id, false, manager)).hasStatusOk();

        var result = changeStatus(id, true, manager);

        assertThat(result).hasStatusOk();
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldRejectReactivatingChildWhileParentIsInactive() {
        var rootId = createdId(uniqueName(), null);
        var childId = createdId(uniqueName(), rootId);
        assertThat(changeStatus(childId, false, manager)).hasStatusOk();
        assertThat(changeStatus(rootId, false, manager)).hasStatusOk();

        var result = changeStatus(childId, true, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
        assertThat(isActive(childId)).isFalse();
    }

    @Test
    void shouldAcceptDeactivatingAnInactiveCategory() {
        var id = createdId(uniqueName(), null);
        assertThat(changeStatus(id, false, manager)).hasStatusOk();

        assertThat(changeStatus(id, false, manager)).hasStatusOk();
    }

    @Test
    void shouldReturnNotFoundWhenChangingStatusOfUnknownCategory() {
        assertThat(changeStatus(Long.MAX_VALUE, false, manager)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldRequireActiveFieldToChangeStatus() {
        var id = createdId(uniqueName(), null);

        var result = mvc.patch().uri("/api/v1/categories/{id}/status", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .with(manager)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // listagem

    @Test
    void shouldListRootsByNameWithChildrenByName() throws Exception {
        var token = UUID.randomUUID().toString().substring(0, 8);
        createdId("000-B-" + token, null);
        var first = createdId("000-A-" + token, null);
        createdId("000-A-" + token + "-y", first);
        createdId("000-A-" + token + "-x", first);

        var result = list("size=100", operator);

        assertThat(result).hasStatusOk();
        var content = json(result).path("content");
        var names = names(content);
        assertThat(names).containsSubsequence("000-A-" + token, "000-B-" + token);
        var root = find(content, "000-A-" + token);
        assertThat(names(root.path("children"))).containsExactly("000-A-" + token + "-x", "000-A-" + token + "-y");
        assertThat(root.path("parentId").isNull()).isTrue();
    }

    @Test
    void shouldNeverListSubcategoryAsRoot() throws Exception {
        var token = UUID.randomUUID().toString().substring(0, 8);
        var rootId = createdId("000-C-" + token, null);
        createdId("000-C-" + token + "-child", rootId);

        var content = json(list("size=100", operator)).path("content");

        assertThat(names(content)).contains("000-C-" + token).doesNotContain("000-C-" + token + "-child");
    }

    @Test
    void shouldFilterByActiveKeepingRootThatHasMatchingChild() throws Exception {
        var token = UUID.randomUUID().toString().substring(0, 8);
        var inactiveRootWithActiveChild = createdId("000-D-" + token, null);
        createdId("000-D-" + token + "-child", inactiveRootWithActiveChild);
        deactivateInDatabase(inactiveRootWithActiveChild);
        var inactiveRootAlone = createdId("000-E-" + token, null);
        deactivateInDatabase(inactiveRootAlone);
        var activeRootWithInactiveChild = createdId("000-F-" + token, null);
        var inactiveChild = createdId("000-F-" + token + "-child", activeRootWithInactiveChild);
        deactivateInDatabase(inactiveChild);

        var onlyActive = json(list("active=true&size=100", operator)).path("content");
        var onlyInactive = json(list("active=false&size=100", operator)).path("content");

        assertThat(names(onlyActive)).contains("000-D-" + token, "000-F-" + token)
                .doesNotContain("000-E-" + token);
        assertThat(find(onlyActive, "000-D-" + token).path("active").asBoolean()).isFalse();
        assertThat(names(find(onlyActive, "000-D-" + token).path("children"))).containsExactly("000-D-" + token + "-child");
        assertThat(names(find(onlyActive, "000-F-" + token).path("children"))).isEmpty();
        assertThat(names(onlyInactive)).contains("000-D-" + token, "000-E-" + token, "000-F-" + token);
        assertThat(names(find(onlyInactive, "000-D-" + token).path("children"))).isEmpty();
        assertThat(names(find(onlyInactive, "000-F-" + token).path("children"))).containsExactly("000-F-" + token + "-child");
    }

    @Test
    void shouldCapPageSizeAtOneHundred() throws Exception {
        var result = list("size=500", operator);

        assertThat(result).hasStatusOk();
        assertThat(json(result).path("size").asInt()).isEqualTo(100);
    }

    @Test
    void shouldReturnEmptyPageBeyondTheLastOne() throws Exception {
        var result = list("page=100000", operator);

        assertThat(result).hasStatusOk();
        assertThat(json(result).path("content").size()).isZero();
    }

    // perfis

    @Test
    void shouldAllowOperatorToListButNotToChange() {
        var id = createdId(uniqueName(), null);

        assertThat(list("", operator)).hasStatusOk();
        assertThat(create(uniqueName(), null, operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(update(id, uniqueName(), null, 0, operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(changeStatus(id, false, operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldRequireAuthentication() {
        assertThat(mvc.get().uri("/api/v1/categories").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/api/v1/categories").contentType(MediaType.APPLICATION_JSON).content("{}")
                .exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.put().uri("/api/v1/categories/1").contentType(MediaType.APPLICATION_JSON).content("{}")
                .exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.patch().uri("/api/v1/categories/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{}").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // apoio

    private MvcTestResult post(String json, RequestPostProcessor user) {
        return mvc.post().uri("/api/v1/categories")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(user)
                .exchange();
    }

    private MvcTestResult create(String name, Long parentId, RequestPostProcessor user) {
        return post(body(name, parentId, null), user);
    }

    private MvcTestResult put(long id, String json, RequestPostProcessor user) {
        return mvc.put().uri("/api/v1/categories/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(user)
                .exchange();
    }

    private MvcTestResult update(long id, String name, Long parentId, long version, RequestPostProcessor user) {
        return put(id, body(name, parentId, version), user);
    }

    private MvcTestResult changeStatus(long id, boolean active, RequestPostProcessor user) {
        return mvc.patch().uri("/api/v1/categories/{id}/status", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}")
                .with(user)
                .exchange();
    }

    private MvcTestResult list(String query, RequestPostProcessor user) {
        return mvc.get().uri("/api/v1/categories?" + query).with(user).exchange();
    }

    private boolean isActive(long id) {
        return jdbc.sql("SELECT active FROM categories WHERE id = :id").param("id", id).query(Boolean.class).single();
    }

    private static List<String> names(JsonNode array) {
        var names = new ArrayList<String>();
        array.forEach(node -> names.add(node.path("name").asString()));
        return names;
    }

    private static JsonNode find(JsonNode array, String name) {
        for (var node : array) {
            if (name.equals(node.path("name").asString())) {
                return node;
            }
        }
        throw new AssertionError("categoria não encontrada na resposta: " + name);
    }

    private long insertProduct(long categoryId, boolean active) {
        return jdbc.sql("""
                INSERT INTO products (sku, name, unit, category_id, active)
                VALUES (:sku, 'Produto da categoria', 'UN', :categoryId, :active)
                RETURNING id
                """)
                .param("sku", "CAT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .param("categoryId", categoryId)
                .param("active", active)
                .query(Long.class)
                .single();
    }

    private static String body(String name, Long parentId, Long version) {
        var json = new StringBuilder("{\"name\": \"").append(name).append('"');
        if (parentId != null) {
            json.append(", \"parentId\": ").append(parentId);
        }
        if (version != null) {
            json.append(", \"version\": ").append(version);
        }
        return json.append('}').toString();
    }

    private Long createdId(String name, Long parentId) {
        assertThat(create(name, parentId, manager)).hasStatus(HttpStatus.CREATED);
        return idOf(name);
    }

    private Long idOf(String name) {
        return jdbc.sql("SELECT id FROM categories WHERE name = :name").param("name", name)
                .query(Long.class).single();
    }

    private String nameOf(long id) {
        return jdbc.sql("SELECT name FROM categories WHERE id = :id").param("id", id).query(String.class).single();
    }

    private Long parentOf(long id) {
        return jdbc.sql("SELECT parent_id FROM categories WHERE id = :id").param("id", id)
                .query(Long.class).optional().orElse(null);
    }

    private long versionOf(long id) {
        return jdbc.sql("SELECT version FROM categories WHERE id = :id").param("id", id).query(Long.class).single();
    }

    private void deactivateInDatabase(long id) {
        jdbc.sql("UPDATE categories SET active = false WHERE id = :id").param("id", id).update();
    }

    private static String uniqueName() {
        return "Categoria " + UUID.randomUUID().toString().substring(0, 8);
    }

    private static JsonNode json(MvcTestResult result) throws Exception {
        return MAPPER.readTree(result.getResponse().getContentAsString());
    }
}
