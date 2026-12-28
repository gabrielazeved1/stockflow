package com.stockflow.inventory.internal;

import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inventory")
class InventoryController {

    private final InventoryQueries queries;

    InventoryController(InventoryQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Consultar saldos",
            description = "Saldo atual por produto, paginado (padrão 20 por página, máximo 100) e ordenado pelo SKU.")
    @ApiProblems(ProblemType.VALIDATION_ERROR)
    PageResponse<BalanceResponse> list(
            @Parameter(description = "Texto buscado no SKU e no nome, sem diferenciar acentos", example = "café")
            @RequestParam(required = false) String q,
            @Parameter(description = "Verdadeiro para listar só os produtos ativos abaixo da quantidade mínima", example = "true")
            @RequestParam(defaultValue = "false") boolean belowMinimum,
            @ParameterObject Pageable pageable) {
        return queries.listBalances(q, belowMinimum, pageable);
    }

    @GetMapping("/{productId}")
    @Operation(summary = "Saldo de um produto", description = "Saldo atual de um produto, ativo ou não.")
    @ApiProblems({ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND})
    BalanceResponse get(@Parameter(description = "Identificador do produto", example = "42")
            @PathVariable long productId) {
        return queries.findBalance(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Produto " + productId + " não encontrado"));
    }
}
