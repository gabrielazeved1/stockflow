package com.stockflow.catalog.internal;

import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryService service;

    CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Listar categorias",
            description = "Lista paginada (padrão 20 por página, máximo 100) das categorias raiz, cada uma com as suas subcategorias.")
    @ApiProblems(ProblemType.VALIDATION_ERROR)
    PageResponse<CategoryResponse> list(
            @Parameter(description = "Só categorias ativas (verdadeiro) ou inativas (falso)", example = "true")
            @RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return service.list(active, pageable);
    }

    @PostMapping
    @Operation(summary = "Cadastrar categoria",
            description = "Cria a categoria ativa. A árvore tem no máximo dois níveis e o pai precisa estar ativo.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.DUPLICATE_RESOURCE,
            ProblemType.INACTIVE_RESOURCE, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN", "MANAGER"})
    @ApiResponse(responseCode = "201", description = "Categoria cadastrada", useReturnTypeSchema = true)
    ResponseEntity<CategoryResponse> create(@Valid @RequestBody CategoryRequest request) {
        var category = service.create(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(category.id())
                .toUri();
        return ResponseEntity.created(location).body(category);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar categoria",
            description = "Exige a versão lida da categoria. Não permite criar uma terceira camada nem ser pai de si mesma.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.DUPLICATE_RESOURCE,
            ProblemType.CONCURRENT_MODIFICATION, ProblemType.INACTIVE_RESOURCE, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN", "MANAGER"})
    CategoryResponse update(@Parameter(description = "Identificador do categoria", example = "3") @PathVariable long id,
            @Valid @RequestBody CategoryUpdateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar categoria",
            description = "Só é possível desativar uma categoria sem subcategorias ativas e sem produtos ativos.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN", "MANAGER"})
    CategoryResponse changeStatus(@Parameter(description = "Identificador do categoria", example = "3") @PathVariable long id,
            @Valid @RequestBody ChangeStatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
