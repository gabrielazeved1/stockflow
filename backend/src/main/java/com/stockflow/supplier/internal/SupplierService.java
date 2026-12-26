package com.stockflow.supplier.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.AuditEvent;
import com.stockflow.shared.ChangeSet;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.DuplicateResourceException;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.ResourceNotFoundException;
import com.stockflow.supplier.SupplierCatalog;
import com.stockflow.supplier.SupplierSnapshot;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class SupplierService implements SupplierCatalog {

    private static final String CNPJ_UNIQUE_CONSTRAINT = "uq_suppliers_cnpj";

    private final SupplierRepository suppliers;
    private final ApplicationEventPublisher events;

    SupplierService(SupplierRepository suppliers, ApplicationEventPublisher events) {
        this.suppliers = suppliers;
        this.events = events;
    }

    @Transactional
    SupplierResponse create(SupplierRequest request) {
        var saved = saveCheckingCnpj(new Supplier(request));
        var response = SupplierResponse.from(saved);
        audit(AuditAction.CREATED, response, changes(null, response).change("active", null, true));
        return response;
    }

    // sem lock no fornecedor: duas edições simultâneas são resolvidas pela versão (ADR-0010)
    @Transactional
    SupplierResponse update(long id, SupplierUpdateRequest request) {
        var supplier = suppliers.findById(id).orElseThrow(() -> notFound(id));
        if (request.version() != supplier.getVersion()) {
            throw new DomainException(ProblemType.CONCURRENT_MODIFICATION,
                    ProblemType.CONCURRENT_MODIFICATION.defaultDetail());
        }
        var before = SupplierResponse.from(supplier);
        supplier.edit(request.fields());
        var saved = saveCheckingCnpj(supplier);
        var after = SupplierResponse.from(saved);
        var changes = changes(before, after);
        if (!changes.isEmpty()) {
            audit(AuditAction.UPDATED, after, changes);
        }
        return after;
    }

    // for update porque a movimentação depende do fornecedor estar ativo (research R6)
    @Transactional
    SupplierResponse changeStatus(long id, boolean active) {
        var supplier = suppliers.findForUpdateById(id).orElseThrow(() -> notFound(id));
        if (supplier.isActive() == active) {
            return SupplierResponse.from(supplier);
        }
        if (active) {
            supplier.activate();
        } else {
            supplier.deactivate();
        }
        var response = SupplierResponse.from(suppliers.saveAndFlush(supplier));
        audit(active ? AuditAction.ACTIVATED : AuditAction.DEACTIVATED, response,
                new ChangeSet().change("active", !active, active));
        return response;
    }

    @Transactional(readOnly = true)
    SupplierResponse get(long id) {
        return suppliers.findById(id)
                .map(SupplierResponse::from)
                .orElseThrow(() -> notFound(id));
    }

    // mandatory porque o lock só vale dentro da transação da movimentação
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public SupplierSnapshot lockForMovement(long id) {
        return suppliers.findForShareById(id)
                .map(s -> new SupplierSnapshot(s.getId(), s.getLegalName(), s.isActive()))
                .orElseThrow(() -> notFound(id));
    }

    // a corrida de dois cadastros com o mesmo CNPJ só aparece aqui, no índice único
    private Supplier saveCheckingCnpj(Supplier supplier) {
        try {
            return suppliers.saveAndFlush(supplier);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && CNPJ_UNIQUE_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new DuplicateResourceException("Já existe um fornecedor com este CNPJ");
            }
            throw ex;
        }
    }

    // before nulo é o cadastro, em que todo campo preenchido conta como mudança
    private static ChangeSet changes(SupplierResponse before, SupplierResponse after) {
        var oldAddress = before == null ? null : before.address();
        var newAddress = after.address();
        return new ChangeSet()
                .change("legalName", before == null ? null : before.legalName(), after.legalName())
                .change("contactName", before == null ? null : before.contactName(), after.contactName())
                .change("cnpj", before == null ? null : before.cnpj(), after.cnpj())
                .change("email", before == null ? null : before.email(), after.email())
                .change("phone", before == null ? null : before.phone(), after.phone())
                .change("street", oldAddress == null ? null : oldAddress.street(), newAddress.street())
                .change("number", oldAddress == null ? null : oldAddress.number(), newAddress.number())
                .change("complement", oldAddress == null ? null : oldAddress.complement(), newAddress.complement())
                .change("district", oldAddress == null ? null : oldAddress.district(), newAddress.district())
                .change("city", oldAddress == null ? null : oldAddress.city(), newAddress.city())
                .change("state", oldAddress == null ? null : oldAddress.state(), newAddress.state())
                .change("zipCode", oldAddress == null ? null : oldAddress.zipCode(), newAddress.zipCode());
    }

    private void audit(AuditAction action, SupplierResponse supplier, ChangeSet changes) {
        events.publishEvent(new AuditEvent(AuditEntityType.SUPPLIER, supplier.id(), action, changes.asMap()));
    }

    private static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Fornecedor " + id + " não encontrado");
    }
}
