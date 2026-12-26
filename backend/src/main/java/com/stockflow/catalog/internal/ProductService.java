package com.stockflow.catalog.internal;

import com.stockflow.catalog.ProductCatalog;
import com.stockflow.catalog.ProductCreated;
import com.stockflow.catalog.ProductDeactivationGuard;
import com.stockflow.catalog.ProductSnapshot;
import com.stockflow.catalog.UnitOfMeasure;
import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.AuditEvent;
import com.stockflow.shared.ChangeSet;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.DuplicateResourceException;
import com.stockflow.shared.InactiveResourceException;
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
    private final CategoryRepository categories;
    private final ApplicationEventPublisher events;
    private final ProductDeactivationGuard deactivationGuard;

    ProductService(ProductRepository products, CategoryRepository categories, ApplicationEventPublisher events,
            ProductDeactivationGuard deactivationGuard) {
        this.products = products;
        this.categories = categories;
        this.events = events;
        this.deactivationGuard = deactivationGuard;
    }

    // for update no produto antes do saldo: mesma ordem das movimentações, que esperam ou veem o produto inativo (research R3)
    @Transactional
    ProductResponse changeStatus(long id, boolean active) {
        var product = products.findForUpdateById(id).orElseThrow(() -> notFound(id));
        if (product.isActive() == active) {
            return ProductResponse.from(product);
        }
        if (active) {
            if (product.getCategoryId() != null) {
                requireActiveCategory(product.getCategoryId());
            }
            product.activate();
        } else {
            deactivationGuard.checkCanDeactivate(id);
            product.deactivate();
        }
        var saved = products.saveAndFlush(product);
        audit(active ? AuditAction.ACTIVATED : AuditAction.DEACTIVATED, saved,
                new ChangeSet().change("active", !active, active));
        return ProductResponse.from(saved);
    }

    @Transactional
    ProductResponse create(CreateProductRequest request) {
        var minQuantity = request.minQuantity() == null ? BigDecimal.ZERO : request.minQuantity();
        requireQuantityAccepted(request.unit(), minQuantity);
        if (request.categoryId() != null) {
            requireActiveCategory(request.categoryId());
        }

        var product = new Product(request.sku(), request.name(), request.unit(), minQuantity,
                request.description(), request.categoryId(), request.costPrice(), request.salePrice());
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
        audit(AuditAction.CREATED, product, new ChangeSet()
                .change("sku", null, product.getSku())
                .change("name", null, product.getName())
                .change("unit", null, product.getUnit())
                .change("minQuantity", null, product.getMinQuantity())
                .change("description", null, product.getDescription())
                .change("categoryId", null, product.getCategoryId())
                .change("costPrice", null, product.getCostPrice())
                .change("salePrice", null, product.getSalePrice())
                .change("active", null, true));
        return ProductResponse.from(product);
    }

    // sem lock no produto: duas edições simultâneas são resolvidas pela versão (ADR-0010)
    @Transactional
    ProductResponse update(long id, UpdateProductRequest request) {
        var product = products.findById(id).orElseThrow(() -> notFound(id));
        if (request.version() != product.getVersion()) {
            throw new DomainException(ProblemType.CONCURRENT_MODIFICATION,
                    ProblemType.CONCURRENT_MODIFICATION.defaultDetail());
        }
        var minQuantity = request.minQuantity() == null ? BigDecimal.ZERO : request.minQuantity();
        requireQuantityAccepted(product.getUnit(), minQuantity);

        var changes = new ChangeSet()
                .change("name", product.getName(), request.name())
                .change("description", product.getDescription(), request.description())
                .change("categoryId", product.getCategoryId(), request.categoryId())
                .change("costPrice", product.getCostPrice(), request.costPrice())
                .change("salePrice", product.getSalePrice(), request.salePrice())
                .change("minQuantity", product.getMinQuantity(), minQuantity);
        if (changes.isEmpty()) {
            return ProductResponse.from(product);
        }
        var categoryChanged = request.categoryId() != null && !request.categoryId().equals(product.getCategoryId());
        if (categoryChanged) {
            requireActiveCategory(request.categoryId());
        }

        product.edit(request.name(), request.description(), request.categoryId(), request.costPrice(),
                request.salePrice(), minQuantity);
        var saved = products.saveAndFlush(product);
        audit(AuditAction.UPDATED, saved, changes);
        return ProductResponse.from(saved);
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

    // for share impede que a categoria seja desativada enquanto este produto ainda não foi confirmado (research R5)
    private void requireActiveCategory(long categoryId) {
        var category = categories.findForShareById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Categoria " + categoryId + " não encontrada"));
        if (!category.isActive()) {
            throw new InactiveResourceException("A categoria " + categoryId + " está inativa");
        }
    }

    private static void requireQuantityAccepted(UnitOfMeasure unit, BigDecimal minQuantity) {
        if (!unit.accepts(minQuantity)) {
            throw new DomainException(ProblemType.VALIDATION_ERROR, "Quantidade mínima inválida para a unidade",
                    Map.of("errors", List.of(Map.of("field", "minQuantity",
                            "message", "não respeita as casas decimais da unidade " + unit))));
        }
    }

    private void audit(AuditAction action, Product product, ChangeSet changes) {
        events.publishEvent(new AuditEvent(AuditEntityType.PRODUCT, product.getId(), action, changes.asMap()));
    }

    private static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Produto " + id + " não encontrado");
    }
}
