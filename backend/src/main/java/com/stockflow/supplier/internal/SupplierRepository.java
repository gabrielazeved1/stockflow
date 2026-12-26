package com.stockflow.supplier.internal;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface SupplierRepository extends JpaRepository<Supplier, Long> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from Supplier s where s.id = :id")
    Optional<Supplier> findForShareById(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Supplier s where s.id = :id")
    Optional<Supplier> findForUpdateById(long id);
}
