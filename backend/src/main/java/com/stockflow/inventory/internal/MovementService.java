package com.stockflow.inventory.internal;

import com.stockflow.catalog.ProductCatalog;
import com.stockflow.catalog.ProductSnapshot;
import com.stockflow.identity.CurrentUser;
import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import com.stockflow.inventory.internal.StockLedger.NewMovement;
import com.stockflow.shared.BusinessRuleException;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.InactiveResourceException;
import com.stockflow.shared.ProblemType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MovementService {

    private final ProductCatalog catalog;
    private final StockLedger ledger;
    private final CurrentUser currentUser;

    MovementService(ProductCatalog catalog, StockLedger ledger, CurrentUser currentUser) {
        this.catalog = catalog;
        this.ledger = ledger;
        this.currentUser = currentUser;
    }

    @Transactional
    MovementResponse recordInbound(InboundRequest request, String idempotencyKey) {
        var product = lockActiveProduct(request.productId());
        requireQuantityForUnit(product, request.quantity());
        requireReasonOf(MovementType.INBOUND, request.reason());
        boolean purchase = request.reason() == MovementReason.PURCHASE;
        if (purchase != (request.unitCost() != null)) {
            throw invalid("unitCost", purchase ? "é obrigatório em compras" : "só é permitido em compras");
        }

        var after = ledger.applyDelta(product.id(), request.quantity())
                .orElseThrow(() -> new IllegalStateException("saldo ausente para o produto " + product.id()));
        var hash = RequestFingerprint.of(MovementType.INBOUND, product.id(), request.quantity(), request.reason(),
                request.unitCost(), request.notes());
        var movement = ledger.insertMovement(new NewMovement(product.id(), MovementType.INBOUND, request.reason(),
                request.quantity(), after.subtract(request.quantity()), after, null, request.unitCost(),
                request.notes(), idempotencyKey, hash, currentUser.id()));
        return MovementResponse.from(movement, product.sku());
    }

    @Transactional
    MovementResponse recordOutbound(OutboundRequest request, String idempotencyKey) {
        var product = lockActiveProduct(request.productId());
        requireQuantityForUnit(product, request.quantity());
        requireReasonOf(MovementType.OUTBOUND, request.reason());

        var delta = request.quantity().negate();
        var after = ledger.applyDelta(product.id(), delta)
                .orElseThrow(() -> new InsufficientStockException(product.sku(),
                        ledger.currentBalance(product.id()), request.quantity()));
        var hash = RequestFingerprint.of(MovementType.OUTBOUND, product.id(), request.quantity(), request.reason(),
                null, request.notes());
        var movement = ledger.insertMovement(new NewMovement(product.id(), MovementType.OUTBOUND, request.reason(),
                delta, after.subtract(delta), after, null, null, request.notes(), idempotencyKey, hash,
                currentUser.id()));
        return MovementResponse.from(movement, product.sku());
    }

    private ProductSnapshot lockActiveProduct(long productId) {
        var product = catalog.lockForMovement(productId);
        if (!product.active()) {
            throw new InactiveResourceException("O produto " + product.sku() + " está inativo");
        }
        return product;
    }

    private static void requireQuantityForUnit(ProductSnapshot product, BigDecimal quantity) {
        if (!product.unit().accepts(quantity)) {
            throw invalid("quantity", "não respeita as casas decimais da unidade " + product.unit());
        }
    }

    private static void requireReasonOf(MovementType type, MovementReason reason) {
        if (!reason.belongsTo(type)) {
            throw new BusinessRuleException("O motivo " + reason + " não é válido para " + type);
        }
    }

    private static DomainException invalid(String field, String message) {
        return new DomainException(ProblemType.VALIDATION_ERROR, "Um ou mais campos são inválidos.",
                Map.of("errors", List.of(Map.of("field", field, "message", message))));
    }
}
