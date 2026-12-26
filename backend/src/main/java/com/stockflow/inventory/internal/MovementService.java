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
import com.stockflow.supplier.SupplierCatalog;
import com.stockflow.supplier.SupplierSnapshot;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MovementService {

    private final ProductCatalog catalog;
    private final SupplierCatalog supplierCatalog;
    private final StockLedger ledger;
    private final CurrentUser currentUser;

    MovementService(ProductCatalog catalog, SupplierCatalog supplierCatalog, StockLedger ledger,
            CurrentUser currentUser) {
        this.catalog = catalog;
        this.supplierCatalog = supplierCatalog;
        this.ledger = ledger;
        this.currentUser = currentUser;
    }

    @Transactional
    RecordedMovement recordInbound(InboundRequest request, String idempotencyKey) {
        var hash = RequestFingerprint.of(MovementType.INBOUND, request.productId(), request.quantity(),
                request.reason(), request.unitCost(), request.notes(), request.supplierId());
        return replayOrRecord(idempotencyKey, hash, userId -> {
            var product = lockActiveProduct(request.productId());
            requireQuantityForUnit(product, request.quantity(), "quantity");
            requireReasonOf(MovementType.INBOUND, request.reason());
            boolean purchase = request.reason() == MovementReason.PURCHASE;
            if (purchase != (request.unitCost() != null)) {
                throw invalid("unitCost", purchase ? "é obrigatório em compras" : "só é permitido em compras");
            }
            var supplier = lockActiveSupplier(request.reason(), request.supplierId());

            var after = ledger.applyDelta(product.id(), request.quantity())
                    .orElseThrow(() -> new IllegalStateException("saldo ausente para o produto " + product.id()));
            var movement = ledger.insertMovement(new NewMovement(product.id(), MovementType.INBOUND,
                    request.reason(), request.quantity(), after.subtract(request.quantity()), after, null,
                    request.unitCost(), request.notes(), idempotencyKey, hash, userId, request.supplierId()));
            return MovementResponse.from(movement, product.sku(), supplier == null ? null : supplier.legalName());
        });
    }

    @Transactional
    RecordedMovement recordOutbound(OutboundRequest request, String idempotencyKey) {
        var hash = RequestFingerprint.of(MovementType.OUTBOUND, request.productId(), request.quantity(),
                request.reason(), null, request.notes(), request.supplierId());
        return replayOrRecord(idempotencyKey, hash, userId -> {
            var product = lockActiveProduct(request.productId());
            requireQuantityForUnit(product, request.quantity(), "quantity");
            requireReasonOf(MovementType.OUTBOUND, request.reason());
            var supplier = lockActiveSupplier(request.reason(), request.supplierId());

            var delta = request.quantity().negate();
            var after = ledger.applyDelta(product.id(), delta)
                    .orElseThrow(() -> new InsufficientStockException(product.sku(),
                            ledger.currentBalance(product.id()), request.quantity()));
            var movement = ledger.insertMovement(new NewMovement(product.id(), MovementType.OUTBOUND,
                    request.reason(), delta, after.subtract(delta), after, null, null, request.notes(),
                    idempotencyKey, hash, userId, request.supplierId()));
            return MovementResponse.from(movement, product.sku(), supplier == null ? null : supplier.legalName());
        });
    }

    @Transactional
    RecordedMovement recordAdjustment(AdjustmentRequest request, String idempotencyKey) {
        var counted = request.countedQuantity();
        var justification = request.justification().strip();
        var hash = RequestFingerprint.of(MovementType.ADJUSTMENT, request.productId(), counted,
                MovementReason.INVENTORY_COUNT, null, justification, null);
        return replayOrRecord(idempotencyKey, hash, userId -> {
            var product = lockActiveProduct(request.productId());
            requireQuantityForUnit(product, counted, "countedQuantity");
            if (justification.length() < 10) {
                throw invalid("justification", "deve ter ao menos 10 caracteres além dos espaços");
            }

            var before = ledger.lockBalance(product.id());
            var delta = counted.subtract(before);
            if (delta.signum() == 0) {
                throw new BusinessRuleException("A contagem é igual ao saldo atual, não há diferença a ajustar");
            }
            ledger.setBalance(product.id(), counted);
            var movement = ledger.insertMovement(new NewMovement(product.id(), MovementType.ADJUSTMENT,
                    MovementReason.INVENTORY_COUNT, delta, before, counted, counted, null, justification,
                    idempotencyKey, hash, userId, null));
            return MovementResponse.from(movement, product.sku(), null);
        });
    }

    // a chave é resolvida antes de qualquer regra, assim o reenvio devolve o original mesmo sem saldo ou com produto inativo
    private RecordedMovement replayOrRecord(String key, String hash, LongFunction<MovementResponse> record) {
        long userId = currentUser.id();
        ledger.lockIdempotencyKey(userId, key);
        var existing = ledger.findByKey(userId, key);
        if (existing.isPresent()) {
            var stored = existing.get();
            if (!stored.movement().requestHash().equals(hash)) {
                throw new IdempotencyKeyReusedException(key);
            }
            return new RecordedMovement(MovementResponse.from(stored.movement(), stored.sku(), stored.supplierName()), true);
        }
        return new RecordedMovement(record.apply(userId), false);
    }

    private ProductSnapshot lockActiveProduct(long productId) {
        var product = catalog.lockForMovement(productId);
        if (!product.active()) {
            throw new InactiveResourceException("O produto " + product.sku() + " está inativo");
        }
        return product;
    }

    // rn18: o fornecedor é exigido ou proibido pelo motivo, e o lock vem depois do produto e antes do saldo
    private SupplierSnapshot lockActiveSupplier(MovementReason reason, Long supplierId) {
        if (reason.requiresSupplier() != (supplierId != null)) {
            throw invalid("supplierId", reason.requiresSupplier()
                    ? "é obrigatório em " + reason
                    : "só é permitido em compras e devoluções ao fornecedor");
        }
        if (supplierId == null) {
            return null;
        }
        var supplier = supplierCatalog.lockForMovement(supplierId);
        if (!supplier.active()) {
            throw new InactiveResourceException("O fornecedor " + supplier.legalName() + " está inativo");
        }
        return supplier;
    }

    private static void requireQuantityForUnit(ProductSnapshot product, BigDecimal quantity, String field) {
        if (!product.unit().accepts(quantity)) {
            throw invalid(field, "não respeita as casas decimais da unidade " + product.unit());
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
