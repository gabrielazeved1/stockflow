package com.stockflow.inventory.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/stock-movements")
class MovementController {

    private final MovementService service;

    MovementController(MovementService service) {
        this.service = service;
    }

    @PostMapping("/inbound")
    ResponseEntity<MovementResponse> inbound(
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody InboundRequest request) {
        return respond(service.recordInbound(request, key));
    }

    @PostMapping("/outbound")
    ResponseEntity<MovementResponse> outbound(
            @RequestHeader("Idempotency-Key") @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String key,
            @Valid @RequestBody OutboundRequest request) {
        return respond(service.recordOutbound(request, key));
    }

    @PostMapping("/adjustments")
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
