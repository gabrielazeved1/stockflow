package com.stockflow.catalog.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.AuditEvent;
import com.stockflow.shared.BusinessRuleException;
import com.stockflow.shared.ChangeSet;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.DuplicateResourceException;
import com.stockflow.shared.InactiveResourceException;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.ResourceNotFoundException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CategoryService {

    private static final String NAME_UNIQUE_INDEX = "uq_categories_parent_name";

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final ApplicationEventPublisher events;

    CategoryService(CategoryRepository categories, ProductRepository products, ApplicationEventPublisher events) {
        this.categories = categories;
        this.products = products;
        this.events = events;
    }

    @Transactional
    CategoryResponse create(CategoryRequest request) {
        if (request.parentId() != null) {
            requireUsableParent(request.parentId());
        }
        var category = saveCheckingName(new Category(request.name(), request.parentId()));
        audit(AuditAction.CREATED, category, new ChangeSet()
                .change("name", null, category.getName())
                .change("parentId", null, category.getParentId())
                .change("active", null, true));
        return CategoryResponse.from(category);
    }

    // for update na própria categoria e for share no pai, sempre nesta ordem (research R5)
    @Transactional
    CategoryResponse update(long id, CategoryUpdateRequest request) {
        var category = categories.findForUpdateById(id).orElseThrow(() -> notFound(id));
        if (request.version() != category.getVersion()) {
            throw new DomainException(ProblemType.CONCURRENT_MODIFICATION,
                    ProblemType.CONCURRENT_MODIFICATION.defaultDetail());
        }
        var oldName = category.getName();
        var oldParentId = category.getParentId();
        if (!Objects.equals(oldParentId, request.parentId())) {
            requireCanMoveUnder(category, request.parentId());
        }
        category.rename(request.name());
        category.moveTo(request.parentId());
        var changes = new ChangeSet()
                .change("name", oldName, category.getName())
                .change("parentId", oldParentId, category.getParentId());
        var saved = saveCheckingName(category);
        if (!changes.isEmpty()) {
            audit(AuditAction.UPDATED, saved, changes);
        }
        return CategoryResponse.from(saved);
    }

    // a contagem vem depois do lock, assim uma criação em andamento termina antes ou enxerga a categoria inativa
    @Transactional
    CategoryResponse changeStatus(long id, boolean active) {
        var category = categories.findForUpdateById(id).orElseThrow(() -> notFound(id));
        if (category.isActive() == active) {
            return CategoryResponse.from(category);
        }
        if (active) {
            requireActiveParentToReactivate(category);
            category.activate();
        } else {
            if (categories.existsByParentIdAndActiveTrue(id)) {
                throw new BusinessRuleException("A categoria tem subcategorias ativas e não pode ser desativada");
            }
            if (products.existsByCategoryIdAndActiveTrue(id)) {
                throw new BusinessRuleException("A categoria tem produtos ativos e não pode ser desativada");
            }
            category.deactivate();
        }
        var saved = categories.saveAndFlush(category);
        audit(active ? AuditAction.ACTIVATED : AuditAction.DEACTIVATED, saved,
                new ChangeSet().change("active", !active, active));
        return CategoryResponse.from(saved);
    }

    @Transactional(readOnly = true)
    PageResponse<CategoryResponse> list(Boolean active, Pageable pageable) {
        var page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        var roots = active == null ? categories.findRoots(page) : categories.findRootsMatching(active, page);
        var rootIds = roots.getContent().stream().map(Category::getId).toList();
        var children = childrenOf(rootIds, active).stream()
                .collect(Collectors.groupingBy(Category::getParentId));
        var content = roots.getContent().stream()
                .map(root -> CategoryResponse.from(root, children.getOrDefault(root.getId(), List.of()).stream()
                        .map(CategoryResponse::from)
                        .toList()))
                .toList();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), roots.getTotalElements());
    }

    private List<Category> childrenOf(List<Long> rootIds, Boolean active) {
        if (rootIds.isEmpty()) {
            return List.of();
        }
        return active == null
                ? categories.findByParentIdInOrderByNameAscIdAsc(rootIds)
                : categories.findByParentIdInAndActiveOrderByNameAscIdAsc(rootIds, active);
    }

    private void requireCanMoveUnder(Category category, Long newParentId) {
        if (newParentId == null) {
            return;
        }
        if (newParentId.equals(category.getId())) {
            throw new BusinessRuleException("Uma categoria não pode ser pai de si mesma");
        }
        if (categories.existsByParentId(category.getId())) {
            throw new BusinessRuleException("A categoria tem subcategorias e não pode virar subcategoria");
        }
        requireUsableParent(newParentId);
    }

    private void requireUsableParent(long parentId) {
        var parent = categories.findForShareById(parentId)
                .orElseThrow(() -> new ResourceNotFoundException("Categoria pai " + parentId + " não encontrada"));
        if (parent.getParentId() != null) {
            throw new BusinessRuleException("A categoria pai já é uma subcategoria, a árvore tem no máximo dois níveis");
        }
        if (!parent.isActive()) {
            throw new InactiveResourceException("A categoria pai está inativa");
        }
    }

    private void requireActiveParentToReactivate(Category category) {
        if (category.getParentId() == null) {
            return;
        }
        var parent = categories.findForShareById(category.getParentId())
                .orElseThrow(() -> new IllegalStateException("categoria pai ausente: " + category.getParentId()));
        if (!parent.isActive()) {
            throw new InactiveResourceException("A categoria pai está inativa");
        }
    }

    private Category saveCheckingName(Category category) {
        try {
            return categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && NAME_UNIQUE_INDEX.equals(violation.getConstraintName())) {
                throw new DuplicateResourceException("Já existe uma categoria chamada \"" + category.getName()
                        + "\" neste nível");
            }
            throw ex;
        }
    }

    private void audit(AuditAction action, Category category, ChangeSet changes) {
        events.publishEvent(new AuditEvent(AuditEntityType.CATEGORY, category.getId(), action, changes.asMap()));
    }

    private static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Categoria " + id + " não encontrada");
    }
}
