package com.stockflow.dashboard.internal;

import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
class DashboardController {

    private final DashboardQueries queries;

    DashboardController(DashboardQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Consultar os indicadores do estoque",
            description = "Seis indicadores lidos do mesmo instante: produtos ativos, valor estimado do estoque (custo de cadastro), "
                    + "estoque baixo, 10 últimas movimentações, top 10 produtos por movimentação e resumo de entradas e saídas "
                    + "por tipo e motivo. O período vale para o top 10 e o resumo, e o padrão são os últimos 30 dias, "
                    + "com máximo de 366.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.FORBIDDEN}, roles = {"ADMIN", "MANAGER"})
    DashboardResponse read(
            @Parameter(description = "Início do período, inclusivo (UTC). Padrão: 30 dias antes do fim", example = "2026-11-26T00:00:00Z")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "Fim do período, exclusivo (UTC). Padrão: agora", example = "2026-12-26T00:00:00Z")
            @RequestParam(required = false) Instant to) {
        return queries.read(DashboardPeriod.resolve(from, to, Instant.now()));
    }
}
