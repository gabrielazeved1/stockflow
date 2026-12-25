package com.stockflow.inventory.internal;

import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ResourceNotFoundException;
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
    PageResponse<BalanceResponse> list(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean belowMinimum, @ParameterObject Pageable pageable) {
        return queries.listBalances(q, belowMinimum, pageable);
    }

    @GetMapping("/{productId}")
    BalanceResponse get(@PathVariable long productId) {
        return queries.findBalance(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Produto " + productId + " não encontrado"));
    }
}
