package com.stockflow.catalog.internal;

import java.util.List;

record CategoryResponse(Long id, String name, Long parentId, boolean active, long version,
        List<CategoryResponse> children) {

    static CategoryResponse from(Category category) {
        return from(category, List.of());
    }

    static CategoryResponse from(Category category, List<CategoryResponse> children) {
        return new CategoryResponse(category.getId(), category.getName(), category.getParentId(),
                category.isActive(), category.getVersion(), children);
    }
}
