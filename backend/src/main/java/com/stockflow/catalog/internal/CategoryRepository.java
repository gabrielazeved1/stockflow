package com.stockflow.catalog.internal;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CategoryRepository extends JpaRepository<Category, Long> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> findForShareById(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> findForUpdateById(long id);

    boolean existsByParentId(long parentId);

    boolean existsByParentIdAndActiveTrue(long parentId);

    @Query("select c from Category c where c.parentId is null order by c.name, c.id")
    Page<Category> findRoots(Pageable pageable);

    // a raiz que não atende ao filtro fica quando tem subcategoria que atende, para a filha não ficar órfã
    @Query("""
            select c from Category c
            where c.parentId is null
              and (c.active = :active
                   or exists (select 1 from Category k where k.parentId = c.id and k.active = :active))
            order by c.name, c.id
            """)
    Page<Category> findRootsMatching(boolean active, Pageable pageable);

    List<Category> findByParentIdInOrderByNameAscIdAsc(Collection<Long> parentIds);

    List<Category> findByParentIdInAndActiveOrderByNameAscIdAsc(Collection<Long> parentIds, boolean active);
}
