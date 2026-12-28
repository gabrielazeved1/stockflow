package com.stockflow.shared.internal;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(info = @Info(title = "StockFlow API", version = "v1"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
class OpenApiConfig {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String PROBLEM_SCHEMA = "Problem";
    private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";
    private static final String[] ALL_ROLES = {"ADMIN", "MANAGER", "OPERATOR"};
    private static final String ROLES_LINE = "Perfis permitidos: ";
    private static final String API_INTRODUCTION = """
            API de gestão de estoque para varejo: cadastros, movimentações de estoque com idempotência, \
            auditoria e indicadores. Autenticação por token JWT no cabeçalho `Authorization: Bearer`.

            ## Catálogo de erros

            Toda resposta de erro segue a RFC 9457 (`application/problem+json`), com o campo `type` \
            tirado desta tabela.

            """;

    @Bean
    OpenApiCustomizer problemAndReplayResponses() {
        return openApi -> {
            openApi.getInfo().setDescription(API_INTRODUCTION + errorCatalog());
            openApi.getComponents().addSchemas(PROBLEM_SCHEMA, problemSchema());
            openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
                operation.getResponses().addApiResponse("default", problemResponse());
                pointExamplesTo(operation, path);
                if (requiresIdempotencyKey(operation)) {
                    documentReplay(operation);
                }
            }));
        };
    }

    // as respostas de erro e os perfis nascem do @ApiProblems, para não repetir o que o SecurityConfig já decide
    @Bean
    OperationCustomizer problemResponsesAndRoles() {
        return (operation, handlerMethod) -> {
            var annotation = handlerMethod.getMethodAnnotation(ApiProblems.class);
            var roles = annotation != null ? annotation.roles() : ALL_ROLES;
            var types = new LinkedHashSet<ProblemType>();
            if (annotation != null) {
                types.addAll(List.of(annotation.value()));
            }
            if (roles.length > 0) {
                types.add(ProblemType.UNAUTHORIZED);
            }
            if (roles.length > 0 && roles.length < ALL_ROLES.length) {
                types.add(ProblemType.FORBIDDEN);
            }
            types.add(ProblemType.INTERNAL_ERROR);
            addProblemResponses(operation, types);

            var description = operation.getDescription() == null ? "" : operation.getDescription().strip();
            operation.setDescription(description + "\n\n" + ROLES_LINE + rolesText(roles) + ".");
            operation.addExtension("x-roles", List.of(roles));
            return operation;
        };
    }

    private static void addProblemResponses(Operation operation, Iterable<ProblemType> types) {
        var byStatus = new LinkedHashMap<Integer, List<ProblemType>>();
        types.forEach(type -> byStatus.computeIfAbsent(type.status().value(), status -> new ArrayList<>()).add(type));
        byStatus.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var examples = new LinkedHashMap<String, Example>();
            entry.getValue().forEach(type -> examples.put(slug(type), new Example().value(problemExample(type))));
            var media = new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_SCHEMA));
            media.setExamples(examples);
            var titles = entry.getValue().stream().map(ProblemType::title).collect(Collectors.joining(" ou "));
            operation.getResponses().addApiResponse(String.valueOf(entry.getKey()),
                    new ApiResponse().description(titles).content(new Content().addMediaType(PROBLEM_MEDIA_TYPE, media)));
        });
    }

    private static Map<String, Object> problemExample(ProblemType type) {
        var example = new LinkedHashMap<String, Object>();
        example.put("type", type.uri().toString());
        example.put("title", type.title());
        example.put("status", type.status().value());
        example.put("detail", type.defaultDetail());
        if (type == ProblemType.VALIDATION_ERROR) {
            example.put("errors", List.of(Map.of("field", "name", "message", "não deve estar em branco")));
        }
        return example;
    }

    private static String slug(ProblemType type) {
        var uri = type.uri().toString();
        return uri.substring(uri.lastIndexOf('/') + 1);
    }

    private static String rolesText(String[] roles) {
        if (roles.length == 0) {
            return "público";
        }
        if (roles.length == 1) {
            return roles[0];
        }
        return String.join(", ", List.of(roles).subList(0, roles.length - 1)) + " e " + roles[roles.length - 1];
    }

    @SuppressWarnings("unchecked")
    private static void pointExamplesTo(Operation operation, String path) {
        operation.getResponses().values().forEach(response -> {
            if (response.getContent() == null || response.getContent().get(PROBLEM_MEDIA_TYPE) == null
                    || response.getContent().get(PROBLEM_MEDIA_TYPE).getExamples() == null) {
                return;
            }
            response.getContent().get(PROBLEM_MEDIA_TYPE).getExamples().values()
                    .forEach(example -> ((Map<String, Object>) example.getValue()).put("instance", path));
        });
    }

    private static String errorCatalog() {
        var table = new StringBuilder("| Tipo | Código HTTP | Título | Quando ocorre |\n| ---- | ----------: | ------ | ------------- |\n");
        for (var type : ProblemType.values()) {
            table.append("| `%s` | %d | %s | %s |%n".formatted(type.uri(), type.status().value(), type.title(),
                    type.defaultDetail()));
        }
        return table.toString();
    }

    private static boolean requiresIdempotencyKey(Operation operation) {
        return operation.getParameters() != null && operation.getParameters().stream()
                .anyMatch(parameter -> IDEMPOTENCY_HEADER.equals(parameter.getName()));
    }

    // o reenvio devolve a movimentação original com 200 em vez de 201
    private static void documentReplay(Operation operation) {
        var created = operation.getResponses().get("201");
        created.addHeaderObject("Location", new Header().schema(new StringSchema()));
        operation.getResponses().addApiResponse("200", new ApiResponse()
                .description("Reenvio idempotente: devolve a movimentação original")
                .content(created.getContent())
                .addHeaderObject("Idempotent-Replayed", new Header().schema(new BooleanSchema())));
    }

    private static ApiResponse problemResponse() {
        var schema = new Schema<>().$ref("#/components/schemas/" + PROBLEM_SCHEMA);
        return new ApiResponse()
                .description("Erro no formato RFC 9457")
                .content(new Content().addMediaType("application/problem+json", new MediaType().schema(schema)));
    }

    private static Schema<?> problemSchema() {
        return new ObjectSchema()
                .addProperty("type", new StringSchema().format("uri").example("/problems/validation-error"))
                .addProperty("title", new StringSchema().example("Dados inválidos"))
                .addProperty("status", new IntegerSchema().example(400))
                .addProperty("detail", new StringSchema().example("Um ou mais campos são inválidos."))
                .addProperty("instance", new StringSchema().format("uri").example("/api/v1/products"))
                .addProperty("errors", new ArraySchema().items(new ObjectSchema()
                        .addProperty("field", new StringSchema().example("name"))
                        .addProperty("message", new StringSchema().example("não deve estar em branco")))
                        .description("Campos inválidos, presente nos erros de validação"));
    }
}
