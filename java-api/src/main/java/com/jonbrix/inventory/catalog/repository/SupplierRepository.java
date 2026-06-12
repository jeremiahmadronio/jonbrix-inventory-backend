package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
            ORDER BY s.supplierName ASC
            """)
    List<Supplier> findAllActive();

    @Query("""
            SELECT COUNT(s) > 0 FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND LOWER(TRIM(s.supplierName)) = LOWER(TRIM(:name))
            """)
    boolean existsActiveByNameIgnoreCase(@Param("name") String name);

    @Query("""
            SELECT COUNT(s) > 0 FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.supplierId <> :supplierId
              AND LOWER(TRIM(s.supplierName)) = LOWER(TRIM(:name))
            """)
    boolean existsActiveByNameIgnoreCaseAndIdNot(
            @Param("name") String name,
            @Param("supplierId") Long supplierId
    );
}
