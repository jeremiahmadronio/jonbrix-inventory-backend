package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.SoldItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/**
 * Spring Data repository for {@link SoldItem}. Provides mechanic-scoped and
 * store-wide service-sales aggregates over non-voided sales.
 */
@Repository
public interface SoldItemRepository extends JpaRepository<SoldItem, Long> {

    interface MechanicSalesProjection {
        Long getMechanicId();
        BigDecimal getTotalSales();
    }

    @Query("""
            SELECT si.mechanic.mechanicId AS mechanicId,
                   COALESCE(SUM(si.unitPrice * si.quantity), 0) AS totalSales
            FROM SoldItem si
            JOIN si.sale s
            WHERE si.mechanic IS NOT NULL
              AND s.voidedAt IS NULL
              AND s.status <> 'Voided'
              AND si.mechanic.mechanicId IN :mechanicIds
            GROUP BY si.mechanic.mechanicId
            """)
    List<MechanicSalesProjection> sumSalesByMechanicIds(@Param("mechanicIds") List<Long> mechanicIds);

    @Query("""
            SELECT COALESCE(SUM(si.unitPrice * si.quantity), 0)
            FROM SoldItem si
            JOIN si.sale s
            JOIN si.mechanic m
            WHERE s.voidedAt IS NULL
              AND s.status <> 'Voided'
              AND m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status <> 'Archived'
            """)
    BigDecimal sumTotalActiveServiceSales();
}
