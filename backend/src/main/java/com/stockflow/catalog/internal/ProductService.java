package com.stockflow.catalog.internal;

import com.stockflow.catalog.ProductCatalog;
import com.stockflow.catalog.ProductCreated;
import com.stockflow.catalog.ProductDeactivationGuard;
import com.stockflow.catalog.ProductSnapshot;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.DuplicateResourceException;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.ResourceNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProductService implements ProductCatalog {

    private static final String SKU_UNIQUE_CONSTRAINT = "products_sku_key";

    private final ProductRepository products;
    private final ApplicationEventPublisher events;
    private final ProductDeactivationGuard deactivationGuard;

    ProductService(ProductRepository products, ApplicationEventPublisher events,
            ProductDeactivationGuard deactivationGuard) {
        this.products = products;
        this.events = events;
        this.deactivationGuard = deactivationGuard;
    }

    // for update no produto antes do saldo: mesma ordem das movimentações, que esperam ou veem o produto inativo (research R3)
    @Transactional
    ProductResponse changeStatus(long id, boolean active) {
        var product = products.findForUpdateById(id).orElseThrow(() -> notFound(id));
        if (active) {
            product.activate();
        } else if (product.isActive()) {
            deactivationGuard.checkCanDeactivate(id);
            product.deactivate();
        }
        return ProductResponse.from(products.saveAndFlush(product));
    }

    @Transactional
    ProductResponse create(CreateProductRequest request) {
        var minQuantity = request.minQuantity() == null ? BigDecimal.ZERO : request.minQuantity();
        if (!request.unit().accepts(minQuantity)) {
            throw new DomainException(ProblemType.VALIDATION_ERROR, "Quantidade mínima inválida para a unidade",
                    Map.of("errors", List.of(Map.of("field", "minQuantity",
                            "message", "não respeita as casas decimais da unidade " + request.unit()))));
        }

        var product = new Product(request.sku(), request.name(), request.unit(), minQuantity);
        try {
            products.saveAndFlush(product);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && SKU_UNIQUE_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new DuplicateResourceException("Já existe um produto com o SKU " + product.getSku());
            }
            throw ex;
        }

        // listener síncrono no inventory cria o saldo zero nesta mesma transação
        events.publishEvent(new ProductCreated(product.getId()));
        return ProductResponse.from(product);
    }

    @Transactional(readOnly = true)
    ProductResponse get(long id) {
        return products.findById(id)
                .map(ProductResponse::from)
                .orElseThrow(() -> notFound(id));
    }

    // mandatory porque o lock só vale dentro da transação da movimentação
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ProductSnapshot lockForMovement(long id) {
        return products.findForShareById(id)
                .map(p -> new ProductSnapshot(p.getId(), p.getSku(), p.getUnit(), p.isActive()))
                .orElseThrow(() -> notFound(id));
    }

    private static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Produto " + id + " não encontrado");
    }
}
