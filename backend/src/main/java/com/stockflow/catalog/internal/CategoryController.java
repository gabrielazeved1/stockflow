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
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryService service;

    CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<CategoryResponse> list(@RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return service.list(active, pageable);
    }

    @PostMapping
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
    CategoryResponse update(@PathVariable long id, @Valid @RequestBody CategoryUpdateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    CategoryResponse changeStatus(@PathVariable long id, @Valid @RequestBody ChangeStatusRequest request) {
        return service.changeStatus(id, request.active());
    }
}
