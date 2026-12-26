package com.stockflow.catalog.internal;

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
@RequestMapping("/api/v1/products")
class ProductController {

    private final ProductService service;
    private final ProductQueries queries;

    ProductController(ProductService service, ProductQueries queries) {
        this.service = service;
        this.queries = queries;
    }

    @GetMapping
    PageResponse<ProductResponse> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) Long categoryId, @RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return queries.list(q, categoryId, active, pageable);
    }

    @PostMapping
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
    ProductResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    ProductResponse update(@PathVariable long id, @Valid @RequestBody UpdateProductRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    ProductResponse changeStatus(@PathVariable long id, @Valid @RequestBody ChangeStatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
