package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import com.stockflow.inventory.internal.InventoryQueries.MovementFilter;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ResourceNotFoundException;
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

    private final MovementService service;
    private final InventoryQueries queries;

    MovementController(MovementService service, InventoryQueries queries) {
        this.service = service;
        this.queries = queries;
    }

    @GetMapping
    PageResponse<MovementResponse> list(@RequestParam(required = false) Long productId,
            @RequestParam(required = false) MovementType type,
            @RequestParam(required = false) MovementReason reason,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @ParameterObject Pageable pageable) {
        return queries.listMovements(new MovementFilter(productId, type, reason, userId, from, to), pageable);
    }

    @GetMapping("/{id}")
    MovementResponse get(@PathVariable long id) {
        return queries.findMovement(id)
                .orElseThrow(() -> new ResourceNotFoundException("Movimentação " + id + " não encontrada"));
    }

    @PostMapping("/inbound")
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> inbound(
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody InboundRequest request) {
        return respond(service.recordInbound(request, key));
    }

    @PostMapping("/outbound")
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> outbound(
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody OutboundRequest request) {
        return respond(service.recordOutbound(request, key));
    }

    @PostMapping("/adjustments")
    @ApiResponse(responseCode = "201", description = "Movimentação registrada", useReturnTypeSchema = true)
    ResponseEntity<MovementResponse> adjustment(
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
