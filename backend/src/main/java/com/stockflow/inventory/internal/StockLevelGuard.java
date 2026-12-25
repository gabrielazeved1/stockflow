package com.stockflow.inventory.internal;

import com.stockflow.catalog.ProductDeactivationGuard;
import com.stockflow.shared.BusinessRuleException;
import org.springframework.stereotype.Component;

@Component
class StockLevelGuard implements ProductDeactivationGuard {

    private final StockLedger ledger;

    StockLevelGuard(StockLedger ledger) {
        this.ledger = ledger;
    }

    @Override
    public void checkCanDeactivate(long productId) {
        var balance = ledger.currentBalance(productId);
        if (balance.signum() != 0) {
            throw new BusinessRuleException("O produto só pode ser desativado com saldo zero, o saldo atual é "
                    + balance.stripTrailingZeros().toPlainString());
        }
    }
}
