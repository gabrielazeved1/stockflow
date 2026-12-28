package com.stockflow.supplier.internal;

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
@RequestMapping("/api/v1/suppliers")
class SupplierController {

    private final SupplierService service;
    private final SupplierQueries queries;

    SupplierController(SupplierService service, SupplierQueries queries) {
        this.service = service;
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Listar fornecedores",
            description = "Lista paginada (padrão 20 por página, máximo 100), ordenada pela razão social.")
    @ApiProblems(ProblemType.VALIDATION_ERROR)
    PageResponse<SupplierResponse> list(
            @Parameter(description = "Texto buscado na razão social, sem diferenciar acentos", example = "boa safra")
            @RequestParam(required = false) String q,
            @Parameter(description = "Só fornecedores ativos (verdadeiro) ou inativos (falso)", example = "true")
            @RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return queries.list(q, active, pageable);
    }

    @PostMapping
    @Operation(summary = "Cadastrar fornecedor",
            description = "Cria o fornecedor ativo. O CNPJ, quando informado, é validado e único.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.DUPLICATE_RESOURCE}, roles = {"ADMIN", "MANAGER"})
    @ApiResponse(responseCode = "201", description = "Fornecedor cadastrado", useReturnTypeSchema = true)
    ResponseEntity<SupplierResponse> create(@Valid @RequestBody SupplierRequest request) {
        var supplier = service.create(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(supplier.id())
                .toUri();
        return ResponseEntity.created(location).body(supplier);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de um fornecedor", description = "Busca um fornecedor pelo identificador.")
    @ApiProblems({ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND})
    SupplierResponse get(@Parameter(description = "Identificador do fornecedor", example = "15") @PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar fornecedor", description = "Exige a versão lida do fornecedor.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.DUPLICATE_RESOURCE,
            ProblemType.CONCURRENT_MODIFICATION}, roles = {"ADMIN", "MANAGER"})
    SupplierResponse update(@Parameter(description = "Identificador do fornecedor", example = "15") @PathVariable long id,
            @Valid @RequestBody SupplierUpdateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar fornecedor",
            description = "Um fornecedor inativo não pode ser usado em novas compras, mas as movimentações antigas continuam.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND}, roles = {"ADMIN", "MANAGER"})
    SupplierResponse changeStatus(@Parameter(description = "Identificador do fornecedor", example = "15") @PathVariable long id,
            @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
