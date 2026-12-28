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
@RequestMapping("/api/v1/products")
class ProductController {

    private final ProductService service;
    private final ProductQueries queries;

    ProductController(ProductService service, ProductQueries queries) {
        this.service = service;
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Listar produtos",
            description = "Lista paginada (padrão 20 por página, máximo 100). Os filtros se combinam.")
    @ApiProblems(ProblemType.VALIDATION_ERROR)
    PageResponse<ProductResponse> list(
            @Parameter(description = "Texto buscado no SKU e no nome, sem diferenciar acentos", example = "café")
            @RequestParam(required = false) String q,
            @Parameter(description = "Só produtos desta categoria", example = "3")
            @RequestParam(required = false) Long categoryId,
            @Parameter(description = "Só produtos ativos (verdadeiro) ou inativos (falso)", example = "true")
            @RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return queries.list(q, categoryId, active, pageable);
    }

    @PostMapping
    @Operation(summary = "Cadastrar produto",
            description = "Cria o produto ativo e com saldo zero. O SKU é único e a categoria precisa estar ativa.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.DUPLICATE_RESOURCE,
            ProblemType.INACTIVE_RESOURCE}, roles = {"ADMIN", "MANAGER"})
    @ApiResponse(responseCode = "201", description = "Produto cadastrado com saldo zero", useReturnTypeSchema = true)
    ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        var product = service.create(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(product.id())
                .toUri();
        return ResponseEntity.created(location).body(product);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de um produto", description = "Busca um produto pelo identificador.")
    @ApiProblems({ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND})
    ProductResponse get(@Parameter(description = "Identificador do produto", example = "42") @PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar produto",
            description = "Exige a versão lida do produto. SKU e unidade não mudam depois do cadastro.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.CONCURRENT_MODIFICATION,
            ProblemType.INACTIVE_RESOURCE}, roles = {"ADMIN", "MANAGER"})
    ProductResponse update(@Parameter(description = "Identificador do produto", example = "42") @PathVariable long id,
            @Valid @RequestBody UpdateProductRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar produto",
            description = "Só é possível desativar um produto com saldo zero.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN", "MANAGER"})
    ProductResponse changeStatus(@Parameter(description = "Identificador do produto", example = "42") @PathVariable long id,
            @Valid @RequestBody ChangeStatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
