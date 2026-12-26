package com.stockflow.supplier.internal;

import com.stockflow.shared.PageResponse;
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
    PageResponse<SupplierResponse> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active, @ParameterObject Pageable pageable) {
        return queries.list(q, active, pageable);
    }

    @PostMapping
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
    SupplierResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    SupplierResponse update(@PathVariable long id, @Valid @RequestBody SupplierUpdateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    SupplierResponse changeStatus(@PathVariable long id, @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
