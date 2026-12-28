package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import com.stockflow.inventory.internal.InventoryQueries.MovementFilter;
import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/stock-movements")
class MovementController {

    private static final String IDEMPOTENCY_KEY_DOC = "Chave única da operação, escolhida por quem chama (até 64 letras, números, hífen ou "
            + "sublinhado). Reenviar a mesma chave com o mesmo corpo devolve a movimentação original com 200 e o "
            + "cabeçalho Idempotent-Replayed. Sem a chave a resposta é 400, e a mesma chave com outro corpo dá 409.";

    private final MovementService service;
    private final InventoryQueries queries;

    MovementController(MovementService service, InventoryQueries queries) {
        this.service = service;
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Consultar movimentações",
            description = "Histórico paginado (padrão 20 por página, máximo 100), da mais recente para a mais antiga. Os filtros se combinam.")
    @ApiProblems(ProblemType.VALIDATION_ERROR)
    PageResponse<MovementResponse> list(
            @Parameter(description = "Só movimentações deste produto", example = "42")
            @RequestParam(required = false) Long productId,
            @Parameter(description = "Só deste tipo", example = "INBOUND")
            @RequestParam(required = false) MovementType type,
            @Parameter(description = "Só com este motivo", example = "PURCHASE")
            @RequestParam(required = false) MovementReason reason,
            @Parameter(description = "Só as registradas por este usuário", example = "7")
            @RequestParam(required = false) Long userId,
            @Parameter(description = "Início do período, inclusivo (UTC)", example = "2026-12-01T00:00:00Z")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "Fim do período, exclusivo (UTC)", example = "2026-12-31T00:00:00Z")
            @RequestParam(required = false) Instant to,
            @ParameterObject Pageable pageable) {
        return queries.listMovements(new MovementFilter(productId, type, reason, userId, from, to), pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de uma movimentação", description = "Busca uma movimentação pelo identificador.")
    @ApiProblems({ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND})
    MovementResponse get(@Parameter(description = "Identificador da movimentação", example = "1001")
            @PathVariable long id) {
        return queries.findMovement(id)
                .orElseThrow(() -> new ResourceNotFoundException("Movimentação " + id + " não encontrada"));
    }

    @PostMapping("/inbound")
    @Operation(summary = "Registrar entrada",
            description = "Soma a quantidade ao saldo do produto e grava a movimentação na mesma transação. "
                    + "Compra exige custo unitário e fornecedor ativo.")
    @ApiProblems({ProblemType.MISSING_IDEMPOTENCY_KEY, ProblemType.IDEMPOTENCY_KEY_REUSED, ProblemType.VALIDATION_ERROR,
            ProblemType.NOT_FOUND, ProblemType.INACTIVE_RESOURCE, ProblemType.BUSINESS_RULE_VIOLATION})
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> inbound(
            @Parameter(description = IDEMPOTENCY_KEY_DOC, example = "venda-2026-12-26-0001", required = true)
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody InboundRequest request) {
        return respond(service.recordInbound(request, key));
    }

    @PostMapping("/outbound")
    @Operation(summary = "Registrar saída",
            description = "Subtrai a quantidade do saldo, sem nunca deixá-lo negativo, e grava a movimentação na mesma transação. "
                    + "Saídas simultâneas do mesmo produto são serializadas.")
    @ApiProblems({ProblemType.MISSING_IDEMPOTENCY_KEY, ProblemType.IDEMPOTENCY_KEY_REUSED, ProblemType.VALIDATION_ERROR,
            ProblemType.NOT_FOUND, ProblemType.INACTIVE_RESOURCE, ProblemType.INSUFFICIENT_STOCK,
            ProblemType.BUSINESS_RULE_VIOLATION})
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> outbound(
            @Parameter(description = IDEMPOTENCY_KEY_DOC, example = "venda-2026-12-26-0001", required = true)
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody OutboundRequest request) {
        return respond(service.recordOutbound(request, key));
    }

    @PostMapping("/adjustments")
    @Operation(summary = "Registrar ajuste de inventário",
            description = "Leva o saldo à quantidade contada e grava a diferença como movimentação. Exige justificativa.")
    @ApiProblems(value = {ProblemType.MISSING_IDEMPOTENCY_KEY, ProblemType.IDEMPOTENCY_KEY_REUSED,
            ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.INACTIVE_RESOURCE,
            ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN", "MANAGER"})
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> adjustment(
            @Parameter(description = IDEMPOTENCY_KEY_DOC, example = "venda-2026-12-26-0001", required = true)
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody AdjustmentRequest request) {
        return respond(service.recordAdjustment(request, key));
    }

    private static ResponseEntity<MovementResponse> respond(RecordedMovement recorded) {
        var movement = recorded.movement();
        if (recorded.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(movement);
        }
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/stock-movements/{id}")
                .buildAndExpand(movement.id())
                .toUri();
        return ResponseEntity.created(location).body(movement);
    }
}
